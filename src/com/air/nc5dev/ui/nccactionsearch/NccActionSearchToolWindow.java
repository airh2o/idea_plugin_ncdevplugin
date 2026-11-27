package com.air.nc5dev.ui.nccactionsearch;

import com.air.nc5dev.util.NcSearchQuery;
import com.intellij.codeInsight.navigation.NavigationUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupManager;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.components.JBList;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.event.DocumentEvent;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * @Author air Email: 209308343@qq.com
 * @Description
 * @Date 2022/8/12 0012 10:09
 * @Param
 * @return
 **/
public class NccActionSearchToolWindow implements ToolWindowFactory {
    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        StartupManager.getInstance(project).runWhenProjectIsInitialized(new Runnable() {
            @Override
            public void run() {
                if (project.isInitialized()) {
                    ContentFactory contentFactory = ContentFactory.SERVICE.getInstance();
                    RestListForm restListForm = RequestPathUtil.getRestListForm(project);

                    // 创建面板
                    Content content = contentFactory.createContent(restListForm.getPanel(), "", false);
                    toolWindow.getContentManager().addContent(content);
                    JBList<RequestPath> jbList = restListForm.getJbList();
                    List<RequestPath> requestPaths = RequestPathUtil.findAllRequestInProject(project);

                    // 输入和粘贴使用相同的模糊搜索，并按相关度排序。
                    // Apply ranked fuzzy search to both typed and pasted queries.
                    restListForm.getRequestSearch().getDocument().addDocumentListener(new DocumentAdapter() {
                        @Override
                        protected void textChanged(@NotNull DocumentEvent event) {
                            NcSearchQuery query = new NcSearchQuery(restListForm.getRequestSearch().getText());
                            List<RequestPath> requests = RequestPathUtil.findAllRequestInProject(project).stream()
                                    .map(item -> Map.entry(item, query.score(item.getPath(), item.getMethod(),
                                            item.getModuleName())))
                                    .filter(match -> match.getValue() >= 0)
                                    .sorted(Map.Entry.<RequestPath, Integer>comparingByValue(Comparator.reverseOrder()))
                                    .map(Map.Entry::getKey).collect(Collectors.toList());
                            DefaultListModel<RequestPath> listModel = RequestPathUtil.getListModel(requests);
                            jbList.setModel(listModel);
                        }
                    });

                    // 自定义list渲染器
                    jbList.setCellRenderer((ListCellRenderer<? super RequestPath>) (list, value, index, isSelected,
                                                                                    cellHasFocus) -> {
                        RequestPath requestPath = value;
                        JLabel jLabel = new JLabel(requestPath.getMethod() + " " + requestPath.getPath());
                        if (cellHasFocus || isSelected) {
                            jLabel.setBackground(JBColor.LIGHT_GRAY);
                            jLabel.setOpaque(true);
                        }
                        return jLabel;
                    });

                    // 填充list
                    DefaultListModel<RequestPath> listModel = RequestPathUtil.getListModel(requestPaths);
                    jbList.setModel(listModel);
                    // 选中监听器
                    // 点击请求 跳转到对应的方法中
                    jbList.addListSelectionListener(e -> {
                        if (e.getValueIsAdjusting()) {
                            JList<RequestPath> item = (JList<RequestPath>) e.getSource();
                            RequestPath selectedValue = item.getSelectedValue();
                            if (null != selectedValue) {
                                NavigationUtil.activateFileWithPsiElement(selectedValue.getPsiMethod(), true);
                            }
                            item.clearSelection();
                        }
                    });
                }
            }
        });
    }
}
