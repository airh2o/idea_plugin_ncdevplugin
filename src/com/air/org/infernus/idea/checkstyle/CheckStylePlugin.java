package com.air.org.infernus.idea.checkstyle;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.extensions.PluginId;

public final class CheckStylePlugin {

    private CheckStylePlugin() {
    }

    /**
     * 与 plugin.xml 的插件 ID 一致。 Use the NC Dev Tool ID from plugin.xml.
     */
    public static final String ID_PLUGIN = "com.air.nc5dev.tool.plugin.nc5devtool";
    public static final String STATE_ID = "NCDevKit-Checkstyle";

    public static String version() {
        try {
            final IdeaPluginDescriptor plugin = PluginManagerCore.getPlugin(PluginId.getId(ID_PLUGIN));
            if (plugin != null) {
                return plugin.getVersion();
            }
        } catch (Throwable ignored) {
            // thrown if plugin isn't initialised, e.g. during tests
        }
        return "unknown";
    }

}
