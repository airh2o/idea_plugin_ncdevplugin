package com.yonyou.uap.studio.connection;

import java.sql.Connection;

/**
 * 将隔离运行的官方 MDP DAO 接到只读预览连接。
 * Supply the isolated official MDP DAO with the read-only preview connection.
 */
public final class ConnectionService {
    private static final ThreadLocal<Connection> CONNECTION = new ThreadLocal<>();

    private ConnectionService() {
    }

    public static void bind(Connection connection) {
        CONNECTION.set(connection);
    }

    public static void unbind() {
        CONNECTION.remove();
    }

    public static Connection getConnection() {
        Connection connection = CONNECTION.get();
        if (connection == null) throw new IllegalStateException("MDP preview connection missing");
        return connection;
    }
}
