package com.yonyou.studio.mdp.services.logger;

/**
 * 保留官方服务日志接口，并避开对 Eclipse 工作台的依赖。
 * Keep the vendor service logging interface without requiring the Eclipse workbench.
 */
public final class Logger {
    private Logger() {
    }

    public static void info(String message) {
        com.yonyou.studio.mdp.database.logger.Logger.info(message);
    }

    public static void warning(String message) {
        com.yonyou.studio.mdp.database.logger.Logger.warning(message);
    }

    public static void error(String message) {
        com.yonyou.studio.mdp.database.logger.Logger.error(message);
    }

    public static void error(String message, Throwable cause) {
        com.yonyou.studio.mdp.database.logger.Logger.error(message, cause);
    }
}
