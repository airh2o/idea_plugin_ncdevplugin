package com.air.nc5dev.util;

import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.enums.NcVersionEnum;
import com.air.nc5dev.util.idea.ProjectUtil;
import com.air.nc5dev.util.ncutils.AESEncode;
import com.air.nc5dev.util.ncutils.NC5xEncode;
import com.air.nc5dev.util.ncutils.NC6xEncode;
import com.air.nc5dev.util.ncutils.NcDsPwdDecoder;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <br/>
 * <br/>
 * <br/>
 *
 * @author 唐粟 Email:209308343@qq.com
 * @date 2020/11/9 11:51
 * @project
 * @Version
 */
public class NCPassWordUtil {
    /**
     * 解码密码明文,支持NC5系列和部分特殊用户
     *
     * @param pass
     * @param expars
     * @return
     */
    @Deprecated
    private static String decode(String pass, Object... expars) {
        if (NcVersionEnum.NC5.equals(ProjectNCConfigUtil.getNCVersion())
                || NcVersionEnum.U8Cloud.equals(ProjectNCConfigUtil.getNCVersion())) {
            return new NC5xEncode().decode(pass);
        }

        if (NcVersionEnum.NC6.equals(ProjectNCConfigUtil.getNCVersion())
                || NcVersionEnum.isNCCOrBIP(ProjectNCConfigUtil.getNCVersion())) {
            return new NC6xEncode().decode(pass, expars);
        }

        return pass;
    }

    /**
     * 加密 密码
     *
     * @param text
     * @return
     */
    public static String encode(String pass, Object... expars) {
        if (NcVersionEnum.NC5.equals(ProjectNCConfigUtil.getNCVersion())
                || NcVersionEnum.U8Cloud.equals(ProjectNCConfigUtil.getNCVersion())) {
            return new NC5xEncode().encode(pass);
        }

        if (NcVersionEnum.NC6.equals(ProjectNCConfigUtil.getNCVersion())
                || NcVersionEnum.isNCCOrBIP(ProjectNCConfigUtil.getNCVersion())) {
            return new NC6xEncode().encode(pass, expars);
        }

        return pass;
    }

    // 使用所属工程的 NC 版本和 HOME 解析密码，临时密码可优先覆盖本次连接。
    // Decode using the owning project's NC version and HOME, giving a session password priority for that connection.
    public static String decode(String dsname, @Nullable Project project, String str, @Nullable String isEncode) {
        if (project == null) {
            project = ProjectUtil.getDefaultProject();
        }
        String nchome = ProjectNCConfigUtil.getNCHomePath(project);
        // 用户本次录入的密码优先，键为 NC HOME 和数据源名。 A session password takes precedence for its home and data source.
        String temporary = TEMP_PASS.get(nchome + ":" + dsname);
        if (temporary != null) return temporary;
        // 其次用"指定密码"持久值（nc.properties，按 project + 数据源隔离），重启 IDEA 后仍生效。
        // 优先于自动解密；空白值视为未指定，不能当密码。
        if (StrUtil.isNotBlank(dsname)) {
            String specified = ProjectNCConfigUtil.getConfigValue(project, specifiedPasswordKey(dsname));
            if (StrUtil.isNotBlank(specified)) return specified;
        }
        if (str == null || str.isEmpty()) return str;
        String password = null;
        boolean nccOrBIP = NcVersionEnum.isNCCOrBIP(ProjectNCConfigUtil.getNCVersion(project));

        if (!nccOrBIP) {
            try {
                password = new NC5xEncode().decode(str);
                if (StrUtil.isNotBlank(password)) {
                    return password;
                }
            } catch (Throwable e) {
            }
        }

        // nc.bs.framework.core.conf.DataSourceConf#setPassword
        // nc.bs.framework.aes.AESEncode#decrypt
        try {
            if (nccOrBIP) {
                if ("true".equalsIgnoreCase(StringUtil.trim(isEncode))) {
                    password = StrUtil.blankToDefault(AESEncode.decrypt(str), "");
                    if (password.equals("ufnull")) {
                        password = null;
                    }
                }
            }
        } catch (Throwable e) {
        }
        // NCC/BIP 高版本新增的解密类型：DES(a-p)、AES-CBC、国密 AES-CTR。
        // 关键点：必须校验结果可读性，解错的二进制乱码不能当成密码返回，否则配置窗口显示乱码、连接也必失败。
        if (nccOrBIP && !NcDsPwdDecoder.isPasswordReadable(password)) {
            String decoded = NcDsPwdDecoder.decode(nchome, str);
            if (NcDsPwdDecoder.isPasswordReadable(decoded)) {
                password = decoded;
            } else {
                password = null;
            }
        }

        if (str.substring(0, 1).equals("#") || !NcDsPwdDecoder.isPasswordReadable(password)) {
            password = decodeByNcc2(str, nchome, password);
        }

        if (!NcDsPwdDecoder.isPasswordReadable(password)) {
            password = decodeByNcc2(str, nchome, password);
        }

        if (!NcDsPwdDecoder.isPasswordReadable(password)) {
            String last = NcDsPwdDecoder.decode(nchome, str);
            if (NcDsPwdDecoder.isPasswordReadable(last)) {
                password = last;
            }
        }

        if (!NcDsPwdDecoder.isPasswordReadable(password)) {
            password = "无法解密 暂不支持,你可以点击 指定密码 让插件记住你指定的密码。";
        }

        return password;
    }

    private static String decodeByNcc2(String str, String nchome, String password) {
        //BIP 其他加密算法？保留原有兜底链路（仅当尚无可读结果时）
        if (str.substring(0, 1).equals("#")) {
            str = str.substring(1);
        }

        //拿一下加密key
        String key = query(nchome);
        try {
            String candidate = aesDecode(key, str);
            if (NcDsPwdDecoder.isPasswordReadable(candidate)) {
                password = candidate;
            }
        } catch (Throwable ignored) {
            // 预期内的兜底失败（非 hex 密文、坏填充等），静默继续走后续兜底，不打印栈刷屏。
        }

        if (!NcDsPwdDecoder.isPasswordReadable(password)) {
            try {
                String candidate = new NC6xEncode().setNcHome(nchome).decodeError(str);
                if (NcDsPwdDecoder.isPasswordReadable(candidate)) {
                    password = candidate;
                }
            } catch (Throwable e) {
                // 预期内的兜底失败（decodeError 对非 hex 密文抛受控异常），静默继续，不打印栈刷屏。
            }
        }
        return password;
    }

    public static Map<Object, String> TEMP_PASS = new ConcurrentHashMap<>();

    /** 指定密码在 nc.properties 中的 key 前缀，按数据源名隔离（nc.properties 本身已按 project 隔离）。 */
    public static final String SPECIFIED_PASSWORD_PREFIX = "specified_password.";

    /** 拼装某数据源的指定密码 key；读写两处共用，避免字符串漂移。 */
    public static String specifiedPasswordKey(String dataSourceName) {
        return SPECIFIED_PASSWORD_PREFIX + dataSourceName;
    }

    public static String query(String ncHome) {
        Properties properties = new Properties();
        File f = new File(ncHome, "ierp");
        f = new File(f, "bin");
        File propFile = new File(f, "key.properties");
        FileInputStream fileStream = null;
        if (propFile.exists()) {
            try {
                fileStream = new FileInputStream(propFile);
                properties.load(fileStream);
                return properties.get("secret_key").toString();
            } catch (Throwable var13) {
                throw new RuntimeException("Query the secret_key properties error!", var13);
            } finally {
                try {
                    if (fileStream != null) {
                        fileStream.close();
                    }
                } catch (Throwable var12) {
                }

            }
        }
        return null;
    }

    static final IvParameterSpec iv = new IvParameterSpec(getUTF8Bytes("1234567890123456"));

    /**
     * 合法 hex：偶数长度且每位都是 0-9a-fA-F。YONPROD 等 a-p 字母的 DES 密文不是 hex，必须在此拦下。
     */
    private static boolean isHex(String value) {
        if (value == null || value.isEmpty() || (value.length() & 1) != 0) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hexDigit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hexDigit) return false;
        }
        return true;
    }

    public static String aesDecode(String secrekey, String encodedString) throws Throwable {
        // 入口先校验 hex：非 hex（如 YONPROD 的 a-p DES 密文）直接返回 null，
        // 避免 parseHexStr2Byte → Integer.parseInt("p",16) 抛 NumberFormatException 刷屏。
        // 这是预期内的兜底失败，调用方 isPasswordReadable(null)=false 会继续走后续兜底。
        if (!isHex(secrekey) || !isHex(encodedString)) return null;
        // 纯 JDK JCE 实现：IDEA 的 JBR 环境里 commons-crypto 的 native OpenSSL 不可用、
        // JceCipher fallback 也未注册，会导致 getCipherInstance 抛 IOException。
        // JDK 自带 JCE 稳定支持 AES/CBC/PKCS5Padding，不依赖 native 库或 BouncyCastle。
        // 入参仍是 hex 字符串、返回 UTF-8 明文，语义与原 commons-crypto 版本完全一致。
        SecretKeySpec keySpec = new SecretKeySpec(parseHexStr2Byte(secrekey), "AES");
        Cipher decipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        decipher.init(Cipher.DECRYPT_MODE, keySpec, iv);
        byte[] decrypted = decipher.doFinal(parseHexStr2Byte(encodedString));
        return asString(ByteBuffer.wrap(decrypted));
    }

    private static String asString(ByteBuffer buffer) {
        ByteBuffer copy = buffer.duplicate();
        byte[] bytes = new byte[copy.remaining()];
        copy.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] getUTF8Bytes(String input) {
        return input.getBytes(StandardCharsets.UTF_8);
    }

    public static String parseByte2HexStr(byte[] buf) {
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < buf.length; ++i) {
            String hex = Integer.toHexString(buf[i] & 255);
            if (hex.length() == 1) {
                hex = '0' + hex;
            }

            sb.append(hex.toUpperCase());
        }

        return sb.toString();
    }

    public static byte[] parseHexStr2Byte(String hexStr) {
        if (hexStr.length() < 1) {
            return null;
        } else {
            byte[] result = new byte[hexStr.length() / 2];

            for (int i = 0; i < hexStr.length() / 2; ++i) {
                int high = Integer.parseInt(hexStr.substring(i * 2, i * 2 + 1), 16);
                int low = Integer.parseInt(hexStr.substring(i * 2 + 1, i * 2 + 2), 16);
                result[i] = (byte) (high * 16 + low);
            }

            return result;
        }
    }
}
