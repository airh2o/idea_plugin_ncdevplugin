package com.air.nc5dev.util.ncutils;

import com.air.nc5dev.util.ProjectNCConfigUtil;
import nc.vo.framework.rsa.Encode;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

public class AESEncode {
    static final IvParameterSpec iv = new IvParameterSpec(getUTF8Bytes("1234567890123456"));
    static final String transform = "AES/CBC/PKCS5Padding";
    private static final String FLAY = "#";
    private static String KEY = null;

    public AESEncode() {
    }

    public static String encrypt(String data) {
        return "#" + aesEncode(data);
    }

    public static String decrypt(String data) {
        String re = null;
        if (data.substring(0, 1).equals("#")) {
            data = data.substring(1);
            try {
                re = aesDecode(data);
            } catch (Throwable e) {
                e.printStackTrace();
                re = (new Encode()).decode(data);
            }
        } else {
            try {
                re = (new Encode()).decode(data);
            } catch (Throwable e) {
                e.printStackTrace();
                re = aesDecode(data);
            }
        }

        return re;
    }

    /** 合法 hex：偶数长度且每位都是 0-9a-fA-F。非 hex（如 a-p DES 密文）不能进 parseHexStr2Byte。 */
    private static boolean isHex(String value) {
        if (value == null || value.isEmpty() || (value.length() & 1) != 0) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hexDigit = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hexDigit) return false;
        }
        return true;
    }

    /** 取当前密钥：有 query() 用它，否则新生成并落盘（与原有逻辑一致）。 */
    private static SecretKeySpec currentKey() throws Throwable {
        if (query() != null) {
            return new SecretKeySpec(parseHexStr2Byte(query()), "AES");
        }
        byte[] keysecByte = AESGeneratorKey.genBindIpKey();
        insert(parseByte2HexStr(keysecByte));
        return new SecretKeySpec(keysecByte, "AES");
    }

    public static String aesEncode(String text) {
        // 纯 JDK JCE，避免 commons-crypto 在 IDEA JBR 下 native OpenSSL 不可用抛 IOException。
        // 失败仍返回 null（保持原语义）。
        try {
            Cipher encipher = Cipher.getInstance(transform);
            encipher.init(Cipher.ENCRYPT_MODE, currentKey(), iv);
            return parseByte2HexStr(encipher.doFinal(getUTF8Bytes(text)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String aesDecode(String encodedString) {
        // 纯 JDK JCE；非 hex 直接返回 null，不抛 NumberFormatException。失败仍返回 null（保持原语义）。
        if (!isHex(encodedString)) return null;
        try {
            Cipher decipher = Cipher.getInstance(transform);
            decipher.init(Cipher.DECRYPT_MODE, currentKey(), iv);
            return new String(decipher.doFinal(parseHexStr2Byte(encodedString)), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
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

    private static byte[] getUTF8Bytes(String input) {
        return input.getBytes(StandardCharsets.UTF_8);
    }

    private static String asString(ByteBuffer buffer) {
        ByteBuffer copy = buffer.duplicate();
        byte[] bytes = new byte[copy.remaining()];
        copy.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static String query() {
        if (KEY != null) {
            return KEY;
        } else {
            String ncHome = ProjectNCConfigUtil.getNCHomePath();
            if (ncHome.contains("bin")) {
                ncHome = ncHome.split("bin")[0];
                ncHome = ncHome.substring(0, ncHome.length() - 1);
            }

            Properties properties = new Properties();
            File propFile = new File(ncHome, "/ierp/bin/key.properties");
            FileInputStream fileStream = null;
            if (propFile.exists()) {
                try {
                    fileStream = new FileInputStream(propFile);
                    properties.load(fileStream);
                    KEY = properties.get("secret_key").toString();
                } catch (Exception var13) {
                } finally {
                    try {
                        if (fileStream != null) {
                            fileStream.close();
                        }
                    } catch (IOException var12) {
                    }

                }
            }

            return KEY;
        }
    }

    public static void insert(String secret_key) {
        String ncHome = ProjectNCConfigUtil.getNCHomePath();
        if (ncHome.contains("bin")) {
            ncHome = ncHome.split("bin")[0];
            ncHome = ncHome.substring(0, ncHome.length() - 1);
        }

        File propFile = new File(ncHome, "/ierp/bin/key.properties");
        Properties properties = new Properties();
        properties.setProperty("secret_key", secret_key);
        FileOutputStream outputStream = null;

        try {
            outputStream = new FileOutputStream(propFile);
            properties.store(outputStream, (String) null);
            KEY = secret_key;
        } catch (Exception var14) {
        } finally {
            if (outputStream != null) {
                try {
                    outputStream.close();
                } catch (IOException var13) {
                }
            }

        }

    }
}
