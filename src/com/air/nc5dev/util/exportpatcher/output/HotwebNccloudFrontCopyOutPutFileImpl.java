package com.air.nc5dev.util.exportpatcher.output;

import com.air.nc5dev.util.idea.LogUtil;
import com.air.nc5dev.vo.ExportContentVO;
import com.air.nc5dev.vo.FileContentVO;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.util.SystemInfo;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

public class HotwebNccloudFrontCopyOutPutFileImpl extends SimpleCopyOutPutFileImpl {
    public void build(ExportContentVO options, FileContentVO file) throws IOException {
        File root = new File(file.getFile()).getCanonicalFile();
        Path dist = root.toPath().resolve("dist");
        if (Files.isSymbolicLink(dist)) throw new IOException("hotwebs/dist 是符号链接，无法清理后构建");
        ProgressIndicator indicator = options.indicator;
        indicator.checkCanceled();
        indicator.setText("正在重新构建前端");
        clearDist(dist, indicator);
        String command = options.getNpmRunCommand();
        if (command == null || command.isBlank()) command = "npm run build";
        List<String> arguments = SystemInfo.isWindows ? List.of("cmd.exe", "/d", "/c", command)
                : List.of("/bin/sh", "-c", command);
        // stderr 与 stdout 合并读取，并检查退出码，避免导出构建失败后残留的文件。
        // Drain both streams and require a successful exit before exporting any artifacts.
        Process process = new ProcessBuilder(arguments).directory(root).redirectErrorStream(true).start();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(),
                SystemInfo.isWindows ? Charset.forName("GBK") : StandardCharsets.UTF_8))) {
            String line;
            String lastOutput = "";
            while ((line = reader.readLine()) != null) {
                indicator.checkCanceled();
                if (!line.isBlank()) lastOutput = line;
                indicator.setText2(line);
            }
            int exit = process.waitFor();
            if (exit != 0) throw new IOException("前端构建失败（退出码 " + exit + "）：" + lastOutput);
            if (!Files.isDirectory(dist)) throw new IOException("构建没有生成 hotwebs/dist");
            LogUtil.infoAndHide("前端构建完成：" + root);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("前端构建已中断", e);
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    private static void clearDist(Path dist, ProgressIndicator indicator) throws IOException {
        if (!Files.exists(dist)) return;
        if (!Files.isDirectory(dist)) throw new IOException("hotwebs/dist 不是目录");
        Files.walkFileTree(dist, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                indicator.checkCanceled();
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                if (error != null) throw error;
                indicator.checkCanceled();
                if (!directory.equals(dist)) Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
