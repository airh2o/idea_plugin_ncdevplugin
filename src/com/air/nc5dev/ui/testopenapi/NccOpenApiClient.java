package com.air.nc5dev.ui.testopenapi;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.parser.Feature;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.intellij.openapi.progress.ProgressIndicator;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;
import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamResult;

import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

final class NccOpenApiClient {
    static final int RESPONSE_LIMIT = 8 * 1024 * 1024;
    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*['\"]?([\\w.-]+)");

    enum Auth {NONE, BEARER, NCC_CLIENT, NCC_PASSWORD}

    static final class Request {
        String base = "", path = "", method = "POST", type = "application/json; charset=UTF-8";
        String headers = "", query = "", body = "", tokenPath = "/nccloud/opm/accesstoken";
        String user = "", clientId = "", clientSecret = "", password = "", publicKey = "", bearer = "";
        String businessCenter = "", tenant = "", level = "L0";
        boolean formToken;
        Auth auth = Auth.NONE;
        int connectSeconds = 10, requestSeconds = 50;
    }

    static final class Trace {
        final String phase;
        final String request;
        final String requestPlain;
        final String requestWire;
        final String response;
        final String responseWire;
        final String body;
        final int status;
        final long durationMs;
        final boolean truncated;

        Trace(String phase, String request, String requestPlain, String requestWire, String response,
              String responseWire, String body, int status, long durationMs, boolean truncated) {
            this.phase = phase;
            this.request = request;
            this.requestPlain = requestPlain;
            this.requestWire = requestWire;
            this.response = response;
            this.responseWire = responseWire;
            this.body = body;
            this.status = status;
            this.durationMs = durationMs;
            this.truncated = truncated;
        }

        @Override
        public String toString() {
            return phase + " · HTTP " + status + " · " + durationMs + " ms";
        }
    }

    static void execute(Request options, boolean tokenOnly, ProgressIndicator progress, Consumer<Trace> log)
            throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(options.connectSeconds))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        Map<String, String> headers = parsePairs(options.headers, ':');
        String body = options.body;
        String securityKey = null;
        boolean ncc = options.auth == Auth.NCC_CLIENT || options.auth == Auth.NCC_PASSWORD;
        if (tokenOnly && !ncc) throw new IllegalArgumentException("请先选择 NCC 认证方式");
        if (ncc) {
            // 按案例完成令牌请求，再用访问令牌和签名发送业务请求。
            // Obtain the token using the sample's NCC protocol, then sign and send the business request.
            progress.setText("正在获取 NCC 访问令牌");
            Map<String, String> params = tokenParameters(options);
            Map<String, String> plainParams = new LinkedHashMap<>(params);
            plainParams.put("client_secret", options.clientSecret);
            if (plainParams.containsKey("password")) plainParams.put("password", options.password);
            URI token = target(options.base, options.tokenPath, true);
            String tokenBody = options.formToken ? encode(params) : "";
            if (!options.formToken) token = withQuery(token, params);
            Trace result = send(client, "获取令牌", "POST", token,
                    Map.of("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8"), tokenBody,
                    formatHeaders(plainParams), options.requestSeconds, true, progress);
            log.accept(result);
            if (result.status < 200 || result.status >= 300) throw new IOException("NCC 令牌请求返回 HTTP " + result.status);
            JSONObject reply = JSON.parseObject(result.body, Feature.DisableSpecialKeyDetect);
            JSONObject data = reply == null ? null : reply.getJSONObject("data");
            if (data == null) data = reply;
            String tokenValue = data == null ? null : data.getString("access_token");
            if (tokenValue == null || tokenValue.isBlank()) throw new IOException("令牌响应没有 access_token");
            if (tokenOnly) return;
            securityKey = data.getString("security_key");
            headers.put("access_token", tokenValue);
            headers.put("client_id", options.clientId);
            headers.put("signature", signature(options.clientId + body + options.publicKey, options.publicKey));
            if (!options.tenant.isBlank()) headers.put("tenant_id", options.tenant);
            body = encodeBody(body, options.level, securityKey);
        } else if (options.auth == Auth.BEARER) {
            if (options.bearer.isBlank()) throw new IllegalArgumentException("请输入 Bearer Token");
            headers.put("Authorization", "Bearer " + options.bearer.trim());
        }
        if (!options.type.isBlank() && headers.keySet().stream().noneMatch(key -> key.equalsIgnoreCase("Content-Type"))) {
            headers.put("Content-Type", options.type);
        }
        progress.setText("正在发送业务请求");
        URI uri = withQuery(target(options.base, options.path, options.auth != Auth.NONE), parsePairs(options.query,
                '='));
        Trace response = send(client, "业务请求", options.method, uri, headers, body, options.body,
                options.requestSeconds, false, progress);
        if (ncc && !"L0".equals(options.level) && response.status >= 200 && response.status < 300 && !response.truncated) {
            try {
                String decoded = decodeBody(response.body, options.level, securityKey);
                response = new Trace(response.phase, response.request, response.requestPlain, response.requestWire,
                        response.response + "\n已按 " + options.level + " 解码。", response.responseWire,
                        decoded, response.status, response.durationMs, false);
            } catch (Exception error) {
                log.accept(response);
                throw new IOException("业务请求已返回，响应解码失败。请核对 NCC 安全级别和返回体。", error);
            }
        }
        log.accept(response);
    }

    private static Map<String, String> tokenParameters(Request options) throws Exception {
        if (options.clientId.isBlank() || options.clientSecret.isBlank() || options.publicKey.isBlank()) {
            throw new IllegalArgumentException("NCC 认证需要 Client ID、Client Secret 和公钥");
        }
        boolean password = options.auth == Auth.NCC_PASSWORD;
        Map<String, String> params = new LinkedHashMap<>();
        params.put("grant_type", password ? "password" : "client_credentials");
        params.put("client_id", options.clientId);
        params.put("client_secret", rsa(options.publicKey, options.clientSecret));
        if (!options.businessCenter.isBlank()) params.put("biz_center", options.businessCenter);
        String message = options.clientId + options.clientSecret;
        if (password) {
            if (options.user.isBlank() || options.password.isBlank())
                throw new IllegalArgumentException("请输入 NCC 用户和密码");
            params.put("username", options.user);
            params.put("password", rsa(options.publicKey, options.password));
            message += options.user + options.password;
        } else if (!options.user.isBlank()) {
            params.put("usercode", options.user);
        }
        params.put("signature", signature(message + options.publicKey, options.publicKey));
        return params;
    }

    private static Trace send(HttpClient client, String phase, String method, URI uri, Map<String, String> headers,
                              String body, String plainBody, int seconds, boolean token, ProgressIndicator progress) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(seconds))
                .method(method, body.isEmpty() ? HttpRequest.BodyPublishers.noBody() :
                        HttpRequest.BodyPublishers.ofString(body));
        headers.forEach(builder::header);
        long start = System.nanoTime();
        CompletableFuture<HttpResponse<byte[]>> pending = client.sendAsync(builder.build(), info -> new BoundedBody());
        HttpResponse<byte[]> response;
        try {
            while (true) {
                progress.checkCanceled();
                try {
                    response = pending.get(150, TimeUnit.MILLISECONDS);
                    break;
                } catch (TimeoutException waiting) {
                    // 连接和读取期间都检查取消及总超时。
                    // Enforce cancellation and the overall deadline while connecting and reading.
                    if (System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(seconds)) {
                        throw new java.net.http.HttpTimeoutException("请求超过 " + seconds + " 秒");
                    }
                }
            }
        } finally {
            if (!pending.isDone()) pending.cancel(true);
        }
        byte[] bytes = response.body();
        boolean truncated = bytes.length > RESPONSE_LIMIT;
        String request = method + " " + uri + "\n" + formatHeaders(headers);
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        String responseSummary = "HTTP " + response.statusCode() + " · " + response.version() + " · "
                + durationMs + " ms · " + bytes.length
                + (truncated ? "+ 字节（预览已截断）" : " 字节") + "\n";
        StringBuilder summary = new StringBuilder(responseSummary);
        response.headers().map().forEach((key, values) -> summary.append(key).append(": ")
                .append(String.join(", ", values)).append('\n'));
        String type = response.headers().firstValue("Content-Type").orElse("");
        Charset charset = UTF8;
        Matcher match = CHARSET.matcher(type);
        if (match.find()) {
            try {
                charset = Charset.forName(match.group(1));
            } catch (IllegalArgumentException ignored) {
            }
        }
        String wire = new String(bytes, 0, Math.min(RESPONSE_LIMIT, bytes.length), charset);
        // 同时保留报文原样和业务明文，便于逐阶段排查加密和压缩配置。
        // Keep the wire payload and decoded payload side by side for debugging encryption and compression.
        String sent = token && body.isEmpty() ? uri.getRawQuery() : body;
        return new Trace(phase, request, plainBody, sent, summary.toString(), wire, wire,
                response.statusCode(), durationMs, truncated);
    }

    static String formatted(String body) {
        String text = body.stripLeading();
        try {
            if (text.startsWith("{") || text.startsWith("[")) {
                return JSON.toJSONString(JSON.parse(text, Feature.DisableSpecialKeyDetect),
                        SerializerFeature.PrettyFormat);
            }
            if (text.startsWith("<") && !text.contains("<!DOCTYPE")) {
                // 禁用 DTD 和外部实体，格式化响应时只读取当前返回体。
                // Disable DTD and external entities so formatting uses only the response body.
                javax.xml.parsers.SAXParserFactory parser = javax.xml.parsers.SAXParserFactory.newInstance();
                parser.setNamespaceAware(true);
                parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                TransformerFactory transformers = TransformerFactory.newInstance();
                transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                transformers.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
                javax.xml.transform.Transformer transformer = transformers.newTransformer();
                transformer.setOutputProperty(OutputKeys.INDENT, "yes");
                StringWriter result = new StringWriter();
                transformer.transform(new SAXSource(parser.newSAXParser().getXMLReader(),
                                new InputSource(new StringReader(body))),
                        new StreamResult(result));
                return result.toString();
            }
        } catch (Exception ignored) {
            return body;
        }
        return body;
    }

    static Map<String, String> parsePairs(String text, char separator) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : text.lines().toArray(String[]::new)) {
            if (line.isBlank() || line.stripLeading().startsWith("#")) continue;
            int at = line.indexOf(separator);
            if (at <= 0) throw new IllegalArgumentException("配置行缺少分隔符 " + separator);
            values.put(line.substring(0, at).trim(), line.substring(at + 1).trim());
        }
        return values;
    }

    private static URI target(String base, String path, boolean auth) {
        URI root = base.isBlank() ? null : URI.create(base.endsWith("/") ? base : base + "/");
        URI uri = root == null ? URI.create(path) : root.resolve(path);
        if (uri.getHost() == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("请输入不含用户信息和片段的 HTTP(S) 请求地址");
        }
        if (auth && root != null && (!uri.getAuthority().equalsIgnoreCase(root.getAuthority())
                || !uri.getScheme().equalsIgnoreCase(root.getScheme()))) {
            throw new IllegalArgumentException("认证请求的服务地址与连接配置不同");
        }
        return uri;
    }

    private static URI withQuery(URI uri, Map<String, String> values) {
        return values.isEmpty() ? uri : URI.create(uri + (uri.getRawQuery() == null ? "?" : "&") + encode(values));
    }

    private static String encode(Map<String, String> values) {
        return values.entrySet().stream().map(entry -> URLEncoder.encode(entry.getKey(), UTF8)
                + "=" + URLEncoder.encode(entry.getValue(), UTF8)).collect(java.util.stream.Collectors.joining("&"));
    }

    private static String formatHeaders(Map<String, String> headers) {
        StringBuilder lines = new StringBuilder();
        headers.forEach((key, value) -> lines.append(key).append(": ").append(value).append('\n'));
        return lines.toString();
    }

    private static String signature(String message, String publicKey) throws Exception {
        SecureRandom deterministic = SecureRandom.getInstance("SHA1PRNG");
        deterministic.setSeed(publicKey.getBytes(UTF8));
        byte[] salt = new byte[16];
        deterministic.nextBytes(salt);
        byte[] hash =
                MessageDigest.getInstance("SHA-256").digest((message + Base64.getEncoder().encodeToString(salt)).getBytes(UTF8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte value : hash) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return hex.toString();
    }

    private static String rsa(String publicKey, String secret) throws Exception {
        String key = publicKey.replace("-----BEGIN PUBLIC KEY-----", "").replace("-----END PUBLIC KEY-----", "");
        RSAPublicKey rsaKey = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(Base64.getMimeDecoder().decode(key)));
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, rsaKey, new OAEPParameterSpec("SHA-256", "MGF1",
                MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] input = secret.getBytes(UTF8);
        int block = (rsaKey.getModulus().bitLength() + 7) / 8 - 66;
        if (block <= 0) throw new IllegalArgumentException("NCC RSA 公钥太短");
        ByteArrayOutputStream encrypted = new ByteArrayOutputStream();
        for (int offset = 0; offset < input.length; offset += block) {
            encrypted.write(cipher.doFinal(input, offset, Math.min(block, input.length - offset)));
        }
        return Base64.getEncoder().encodeToString(encrypted.toByteArray());
    }

    static String encodeBody(String body, String level, String key) throws Exception {
        switch (level) {
            case "L1":
                return aes(body, key, true);
            case "L2":
                return gzip(body, true);
            case "L3":
                return aes(gzip(body, true), key, true);
            case "L4":
                return gzip(aes(body, key, true), true);
            default:
                return body;
        }
    }

    static String decodeBody(String body, String level, String key) throws Exception {
        switch (level) {
            case "L1":
                return aes(body, key, false);
            case "L2":
                return gzip(body, false);
            case "L3":
                return gzip(aes(body, key, false), false);
            case "L4":
                return aes(gzip(body, false), key, false);
            default:
                return body;
        }
    }

    private static String aes(String text, String key, boolean encrypt) throws Exception {
        if (key == null || key.length() < 16) throw new IOException("令牌响应没有有效的 security_key");
        Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
        cipher.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(Base64.getMimeDecoder().decode(key), "AES"), new IvParameterSpec(key.substring(0,
                        16).getBytes(UTF8)));
        if (encrypt) return Base64.getEncoder().encodeToString(cipher.doFinal(text.getBytes(UTF8)));
        return new String(cipher.doFinal(Base64.getMimeDecoder().decode(text)), UTF8);
    }

    private static String gzip(String text, boolean compress) throws IOException {
        if (compress) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (GZIPOutputStream stream = new GZIPOutputStream(output)) {
                stream.write(text.getBytes(UTF8));
            }
            return Base64.getEncoder().encodeToString(output.toByteArray());
        }
        try (GZIPInputStream stream =
                     new GZIPInputStream(new ByteArrayInputStream(Base64.getMimeDecoder().decode(text)))) {
            byte[] decoded = stream.readNBytes(RESPONSE_LIMIT + 1);
            if (decoded.length > RESPONSE_LIMIT) throw new IOException("解压后的内容超过预览大小限制");
            return new String(decoded, UTF8);
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription value) {
            subscription = value;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                byte[] data = new byte[Math.min(RESPONSE_LIMIT + 1 - bytes.size(), chunk.remaining())];
                chunk.get(data);
                bytes.write(data, 0, data.length);
                if (bytes.size() > RESPONSE_LIMIT) {
                    result.complete(bytes.toByteArray());
                    subscription.cancel();
                    return;
                }
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable error) {
            result.completeExceptionally(error);
        }

        @Override
        public void onComplete() {
            result.complete(bytes.toByteArray());
        }
    }
}
