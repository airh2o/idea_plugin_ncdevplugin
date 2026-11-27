package com.yonyou.studio.mdp.database.logger;

/**
 * 独立运行官方 DAO 时将 Eclipse 日志转交 IDEA 日志。
 * Forward diagnostics from the isolated official DAO to the IDEA log.
 */
public final class Logger {
    private static final com.intellij.openapi.diagnostic.Logger LOG =
            com.intellij.openapi.diagnostic.Logger.getInstance("NC.MDP.Database");

    private Logger() {
    }

    public static void info(String message) {
        LOG.debug(message);
    }

    public static void warning(String message) {
        LOG.debug(message);
    }

    public static void error(String message) {
        LOG.debug(message);
    }

    public static void error(String message, Throwable cause) {
        LOG.debug(message, cause);
    }

    public static void setThreadState(String message) {
        LOG.debug(message);
    }
}
