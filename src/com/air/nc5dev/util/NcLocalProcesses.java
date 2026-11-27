package com.air.nc5dev.util;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.intellij.util.execution.ParametersListUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 从系统进程表发现本机 NC 进程。 Discover local NC processes from the operating system.
 */
public final class NcLocalProcesses {
    private static final String SERVER = "ufmiddle.start.tomcat.StartDirectServer";
    private static final String CLIENT = "nc.starter.test.JStarter";
    private static final String WINDOWS_QUERY = "[Console]::OutputEncoding=[Text.UTF8Encoding]::new($false);"
            + "$rows=@(Get-CimInstance Win32_Process -Filter \"Name='java.exe' OR Name='javaw.exe'\" -ErrorAction " +
            "Stop |"
            + " ForEach-Object { [PSCustomObject]@{ pid=$_.ProcessId; exe=$_.ExecutablePath; cmd=$_.CommandLine;"
            + " start=if($_.CreationDate){$_.CreationDate.ToUniversalTime().ToString('o')} } });"
            + "ConvertTo-Json -InputObject $rows -Compress";
    private static final Pattern PS_PROCESS = Pattern.compile("^\\s*(\\d+)\\s+(.+)$");
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains(
            "windows");

    private NcLocalProcesses() {
    }

    public static List<Entry> list(Runnable checkCanceled) throws IOException {
        List<Entry> entries;
        try {
            entries = WINDOWS ? windowsProcesses(checkCanceled) : unixProcesses(checkCanceled);
        } catch (IOException systemFailure) {
            entries = ProcessHandle.allProcesses().map(handle -> fromHandle(handle, null, null, checkCanceled))
                    .filter(java.util.Objects::nonNull).collect(Collectors.toCollection(ArrayList::new));
            if (entries.isEmpty()) throw systemFailure;
        }
        entries.sort(Comparator.comparingLong(entry -> entry.pid));
        return entries;
    }

    private static List<Entry> windowsProcesses(Runnable checkCanceled) throws IOException {
        String script = Base64.getEncoder().encodeToString(WINDOWS_QUERY.getBytes(StandardCharsets.UTF_16LE));
        String output = query(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", script),
                checkCanceled);
        List<Entry> entries = new ArrayList<>();
        try {
            JSONArray processes = JSON.parseArray(output.strip());
            if (processes == null) return entries;
            for (int i = 0; i < processes.size(); i++) {
                checkCanceled.run();
                JSONObject row = processes.getJSONObject(i);
                long pid = row.getLongValue("pid");
                String command = row.getString("cmd");
                if (command == null || command.isBlank()) continue;
                Instant identity = ProcessHandle.of(pid).flatMap(process -> process.info().startInstant()).orElse(null);
                String start = row.getString("start");
                if (identity != null && start != null
                        && Math.abs(identity.toEpochMilli() - Instant.parse(start).toEpochMilli()) > 5) continue;
                Entry entry = parse(pid, row.getString("exe"), command, ParametersListUtil.parse(command), true,
                        identity, "");
                if (entry != null) entries.add(entry);
            }
        } catch (com.alibaba.fastjson.JSONException | java.time.format.DateTimeParseException e) {
            throw new IOException("无法读取 Windows 进程信息", e);
        }
        return entries;
    }

    private static List<Entry> unixProcesses(Runnable checkCanceled) throws IOException {
        String output = query(List.of("ps", "-axww", "-o", "pid=,command="), checkCanceled);
        List<Entry> entries = new ArrayList<>();
        for (String line : output.split("\\R")) {
            checkCanceled.run();
            if (!line.contains(SERVER) && !line.contains(CLIENT)) continue;
            Matcher matcher = PS_PROCESS.matcher(line);
            if (!matcher.matches()) continue;
            long pid = Long.parseLong(matcher.group(1));
            ProcessHandle handle = ProcessHandle.of(pid).orElse(null);
            if (handle == null) continue;
            Entry entry = fromHandle(handle, matcher.group(2), cwdHome(pid), checkCanceled);
            if (entry != null) entries.add(entry);
        }
        return entries;
    }

    private static Entry fromHandle(ProcessHandle handle, String displayCommand, String cwdHome,
                                    Runnable checkCanceled) {
        checkCanceled.run();
        ProcessHandle.Info info = handle.info();
        String command = displayCommand != null ? displayCommand : info.commandLine().orElse("");
        if (!command.contains(SERVER) && !command.contains(CLIENT)) return null;
        String executable = info.command().orElse("");
        String[] nativeArgs = info.arguments().orElse(null);
        List<String> arguments = nativeArgs == null ? ParametersListUtil.parse(command) : List.of(nativeArgs);
        return parse(handle.pid(), executable, command, arguments, nativeArgs == null,
                info.startInstant().orElse(null), cwdHome);
    }

    static Entry parse(long pid, String executable, String command, List<String> arguments, boolean includesExecutable,
                       Instant started, String cwdHome) {
        if (arguments.isEmpty()) return null;
        String java = executable == null || executable.isBlank() ? arguments.get(0) : executable;
        String name =
                java.replace('\\', '/').substring(java.replace('\\', '/').lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        if (!List.of("java", "javaw", "java.exe", "javaw.exe").contains(name)) return null;
        String launcher = launcher(arguments, includesExecutable ? 1 : 0);
        if (!SERVER.equals(launcher) && !CLIENT.equals(launcher)) return null;
        boolean server = SERVER.equals(launcher);
        String home = property(arguments, "nc.server.location", property(arguments, "nc.home", cwdHome == null ? "" :
                cwdHome));
        String host = server ? "" : property(arguments, "nc.jstart.server", "127.0.0.1");
        String port = server ? property(arguments, "nc.http.port", "") : property(arguments, "nc.jstart.port", "80");
        return new Entry(pid, server ? "服务端" : "重量端", java, home, host, port, command, started);
    }

    private static String launcher(List<String> arguments, int start) {
        for (int i = start; i < arguments.size(); i++) {
            String arg = arguments.get(i);
            if (List.of("-cp", "-classpath", "--class-path", "-p", "--module-path", "--add-modules",
                    "--add-opens", "--add-exports", "--add-reads", "--patch-module").contains(arg)) {
                i++;
            } else if (!arg.startsWith("-") && !arg.startsWith("@")) {
                return arg;
            }
        }
        return "";
    }

    private static String property(List<String> arguments, String name, String fallback) {
        String key = "-D" + name + "=";
        return arguments.stream().filter(arg -> arg.startsWith(key)).map(arg -> arg.substring(key.length()))
                .reduce((first, last) -> last).orElse(fallback);
    }

    private static String cwdHome(long pid) {
        try {
            Path cwd = Path.of("/proc", Long.toString(pid), "cwd").toRealPath();
            if (Files.isDirectory(cwd.resolve("modules")) || Files.isDirectory(cwd.resolve("hotwebs")))
                return cwd.toString();
        } catch (IOException | SecurityException ignored) {
            // macOS 等平台没有 /proc。 Some platforms, including macOS, have no /proc.
        }
        return "";
    }

    public static void terminate(Entry entry) throws IOException {
        ProcessHandle process = ProcessHandle.of(entry.pid).orElse(null);
        // 防止 PID 重用后误杀。 Never terminate a reused PID or our own IDE process.
        if (process == null || entry.pid == ProcessHandle.current().pid() || entry.started == null
                || !process.info().startInstant().filter(entry.started::equals).isPresent()) {
            throw new IOException("进程已退出或身份已变化，请刷新列表。");
        }
        if (!process.destroyForcibly() && process.isAlive()) throw new IOException("系统拒绝结束该进程。");
        try {
            process.onExit().get(4, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("等待进程退出时被中断。", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IOException("系统尚未确认该进程退出，请刷新核对。", e);
        }
    }

    private static String query(List<String> command, Runnable checkCanceled) throws IOException {
        Path output = Files.createTempFile("nc-local-processes-", ".txt");
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectOutput(output.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                checkCanceled.run();
                if (System.nanoTime() > deadline) throw new IOException("系统进程查询超时");
            }
            if (process.exitValue() != 0) throw new IOException("系统进程查询失败，退出码 " + process.exitValue());
            return Files.readString(output, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("系统进程查询被中断", e);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            try {
                Files.deleteIfExists(output);
            } catch (IOException ignored) {
                output.toFile().deleteOnExit();
            }
        }
    }

    public static final class Entry {
        public final long pid;
        public final String type;
        public final String java;
        public final String home;
        public final String host;
        public final String port;
        public final String command;
        public final Instant started;

        Entry(long pid, String type, String java, String home, String host, String port, String command,
              Instant started) {
            this.pid = pid;
            this.type = type;
            this.java = java;
            this.home = home;
            this.host = host;
            this.port = port;
            this.command = command;
            this.started = started;
        }
    }
}
