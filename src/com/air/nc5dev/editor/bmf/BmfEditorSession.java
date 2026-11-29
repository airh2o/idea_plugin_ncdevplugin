package com.air.nc5dev.editor.bmf;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;

import java.beans.PropertyChangeListener;
import java.beans.PropertyChangeSupport;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 按文件共享画板的内存草稿，并在草稿变化时通知所有监听者。
 * 同一 VirtualFile 的"元数据画板"和独立"XML视图"通过本会话看到同一份 dom4j 文档，
 * 从而保证属性编辑、粘贴、撤销重做与保存后的 version 变化都能实时反映到 XML视图。
 * <p>
 * 另外承载三类协同通道：
 * <ul>
 *   <li>xml / reloaded：草稿刷新与强制重载（原有能力）；</li>
 *   <li>selection：画板选中节点 ↔ XML视图光标位置的双向定位，按节点唯一 key 去重以打破回环；</li>
 *   <li>baseline：最近一次加载/保存后的 XML 文本，作为变更高亮基线（纯视图状态，绝不参与保存与 version 计算）。</li>
 * </ul>
 * Shares the in-memory canvas draft per VirtualFile and broadcasts changes to listeners.
 */
final class BmfEditorSession {
    private static final Key<BmfEditorSession> KEY = Key.create("nc.bmf.editor.session");

    /** 由节点持久 id 生成双向定位用的唯一 key。 */
    static String keyForId(String id) {
        return id == null || id.isEmpty() ? null : "id:" + id;
    }

    /** 从定位 key 还原节点持久 id。 */
    static String idFromKey(String key) {
        return key != null && key.startsWith("id:") ? key.substring(3) : null;
    }

    /** 取（必要时创建）该文件对应的共享会话。 */
    static BmfEditorSession get(VirtualFile file) {
        BmfEditorSession session = file.getUserData(KEY);
        if (session == null) {
            synchronized (file) {
                session = file.getUserData(KEY);
                if (session == null) {
                    session = new BmfEditorSession();
                    file.putUserData(KEY, session);
                }
            }
        }
        return session;
    }

    /** 当前画板持有的文档；未加载完成时为 null。 */
    private volatile BmfCanvasDocument model;
    /** 当前已加载的画板面板，供 XML视图反向应用修改；画板关闭时注销。 */
    private volatile BmfCanvasPanel canvas;
    /** XML视图里用户正在编辑的文本；null 表示没有未应用的草稿。 */
    private String viewDraft;
    private String viewBaseXml;
    /** "xml" 属性的监听者集合。 */
    private final PropertyChangeSupport changes = new PropertyChangeSupport(this);
    /** "reloaded" 强制重载通道：应用/保存成功后无条件归一 XML视图，不受焦点保护影响。 */
    private final PropertyChangeSupport reloaded = new PropertyChangeSupport(this);
    /** "selection" 双向定位通道：画板与 XML视图共享当前聚焦节点的唯一 key。 */
    private final PropertyChangeSupport selection = new PropertyChangeSupport(this);
    private final AtomicReference<String> selectedKey = new AtomicReference<>();
    /** 变更高亮基线：最近一次加载/保存成功后的 XML 文本。 */
    private volatile String baselineXml;

    /** 画板加载完成后发布草稿，并立即通知可能已经打开的 XML视图。 */
    void publish(BmfCanvasDocument m) {
        this.model = m;
        // 首次加载确立基线，后续编辑相对此基线高亮；重复 publish（重开画板）也会刷新基线。
        if (baselineXml == null) baselineXml = m.xml.asXML();
        fireXmlChanged();
    }

    /** 取当前草稿的 XML 文本；草稿尚未就绪时返回 null。 */
    String currentXml() {
        BmfCanvasDocument m = model;
        return m == null ? null : m.xml.asXML();
    }

    /** 广播草稿内容已变化（属性编辑/粘贴/撤销重做均调用；保存成功后走 setBaseline + fireXmlReloaded）。 */
    void fireXmlChanged() {
        changes.firePropertyChange("xml", null, null);
    }

    void addXmlListener(PropertyChangeListener l) {
        changes.addPropertyChangeListener("xml", l);
    }

    void removeXmlListener(PropertyChangeListener l) {
        changes.removePropertyChangeListener("xml", l);
    }

    void addXmlReloadListener(PropertyChangeListener l) {
        reloaded.addPropertyChangeListener("reloaded", l);
    }

    void removeXmlReloadListener(PropertyChangeListener l) {
        reloaded.removePropertyChangeListener("reloaded", l);
    }

    /** 通知 XML视图无条件重载画板内容（用于应用/保存成功后的草稿归一）。 */
    void fireXmlReloaded() {
        reloaded.firePropertyChange("reloaded", null, null);
    }

    /** 更新变更高亮基线（仅加载完成与保存成功后调用）。纯视图状态，不触碰 model 的 version。 */
    void setBaseline(String xml) {
        baselineXml = xml;
    }

    String baselineXml() {
        return baselineXml;
    }

    /**
     * 设置当前聚焦节点 key（画板与 XML视图共用）。用相等判断去重，打破定位回环：
     * 一方设置后另一方收到事件做定位，定位引发的反向事件因 key 相同被忽略。
     *
     * @return true 表示发生了实际变化并广播；false 表示与当前相同被忽略。
     */
    boolean setSelectedKey(String key) {
        String old = selectedKey.get();
        if (Objects.equals(old, key)) return false;
        selectedKey.set(key);
        selection.firePropertyChange("selection", old, key);
        return true;
    }

    String selectedKey() {
        return selectedKey.get();
    }

    void addSelectionListener(PropertyChangeListener l) {
        selection.addPropertyChangeListener("selection", l);
    }

    void removeSelectionListener(PropertyChangeListener l) {
        selection.removePropertyChangeListener("selection", l);
    }

    /** 画板加载完成后登记自身，打开 XML视图即可反向应用修改。 */
    void registerCanvas(BmfCanvasPanel c) {
        canvas = c;
    }

    /** 画板销毁时注销，避免向已销毁的面板应用 XML。 */
    void unregisterCanvas(BmfCanvasPanel c) {
        if (canvas == c) {
            canvas = null;
            clearViewEdit();
        }
    }

    // 仅实际键入的文本才进入待应用状态，同时记录用户开始编辑时看到的版本。
    // Only real XML edits become pending, with the model version from which the text was rendered.
    void recordViewEdit(String text, String baseXml) {
        viewDraft = text;
        viewBaseXml = baseXml;
        if (Objects.equals(text, currentXml())) clearViewEdit();
    }

    void clearViewEdit() {
        viewDraft = null;
        viewBaseXml = null;
    }

    /** 读取 XML视图当前草稿文本。 */
    String viewDraft() {
        return viewDraft;
    }

    String viewBaseXml() { return viewBaseXml; }

    /**
     * 把 XML视图的草稿应用到画板。应用成功后画板的 changed 回调会广播刷新，
     * XML视图随之重新读到规范化后的 XML，草稿归一，不会重复应用。
     *
     * @return null 表示成功；否则返回可直接展示给用户的错误说明。
     */
    String applyPendingXml() {
        if (viewDraft == null) return null;
        BmfCanvasPanel c = canvas;
        if (c == null) return "画板尚未加载完成，无法应用 XML 修改";
        try {
            if (!c.commitCell()) return "请先结束当前单元格编辑";
            String current = currentXml();
            if (!Objects.equals(viewDraft, current)) {
                if (!Objects.equals(viewBaseXml, current)) {
                    return "XML 输入期间画板草稿已变化。两边的编辑均已保留，请先核对并合并。";
                }
                c.applyXmlFromView(viewDraft);
            }
            clearViewEdit();
            fireXmlReloaded();
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }
}
