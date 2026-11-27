package com.air.nc5dev.ui;

import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;

// 集中维护弹框的边距、输入伸缩和滚动区，让各功能用一致的布局。
// Centralize spacing, input resizing, and scroll regions so dialogs use consistent layout rules.
public final class DialogForm extends JPanel {
    private int row;

    public DialogForm() {
        super(new GridBagLayout());
        setBorder(JBUI.Borders.empty(8, 12));
    }

    public void addField(String caption, JComponent field, JComponent... buttons) {
        JLabel label = new JLabel(caption);
        label.setLabelFor(field);
        addField(label, field, buttons);
    }

    void addField(JLabel label, JComponent field, JComponent... buttons) {
        label.setLabelFor(field);
        GridBagConstraints constraints = constraints();
        add(label, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        if (buttons.length == 0) {
            constraints.gridwidth = GridBagConstraints.REMAINDER;
        }
        add(field, constraints);

        constraints.weightx = 0;
        constraints.fill = GridBagConstraints.NONE;
        for (JComponent button : buttons) {
            constraints.gridx++;
            add(button, constraints);
        }
        row++;
    }

    // 窄侧栏让输入框用满可用宽度。 Stack inspector labels so inputs can use the full sidebar width.
    public void addStackedField(String caption, JComponent field) {
        JLabel label = new JLabel(caption);
        label.setLabelFor(field);
        GridBagConstraints labelConstraints = constraints();
        labelConstraints.insets = JBUI.insets(6, 4, 2, 4);
        labelConstraints.gridwidth = GridBagConstraints.REMAINDER;
        add(label, labelConstraints);
        row++;

        GridBagConstraints inputConstraints = constraints();
        inputConstraints.insets = JBUI.insets(0, 4, 4, 4);
        inputConstraints.gridwidth = GridBagConstraints.REMAINDER;
        inputConstraints.weightx = 1;
        inputConstraints.fill = GridBagConstraints.HORIZONTAL;
        add(field, inputConstraints);
        row++;
    }

    public void addRow(JComponent component) {
        addRow(component, 0);
    }

    void addRow(JComponent component, double weight) {
        GridBagConstraints constraints = constraints();
        constraints.gridwidth = GridBagConstraints.REMAINDER;
        constraints.weightx = 1;
        constraints.weighty = weight;
        constraints.fill = weight > 0 ? GridBagConstraints.BOTH : GridBagConstraints.HORIZONTAL;
        add(component, constraints);
        row++;
    }

    public JPanel atTop() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(this, BorderLayout.NORTH);
        return panel;
    }

    public static JBScrollPane scroll(JComponent content) {
        JBScrollPane pane = new JBScrollPane(content);
        pane.getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));
        return pane;
    }

    public static void install(JPanel panel) {
        panel.setLayout(new GridBagLayout());
        panel.setBorder(JBUI.Borders.empty(8, 12));
    }

    public static void addControl(JPanel panel, JComponent component, int column, int row, int span) {
        place(panel, component, column, row, span, GridBagConstraints.NONE);
    }

    public static void addInput(JPanel panel, JComponent component, int column, int row, int span) {
        if (component instanceof JTextField) {
            JTextField field = (JTextField) component;
            if (field.getColumns() == 0) {
                field.setColumns(16);
            }
        }
        place(panel, component, column, row, span, GridBagConstraints.HORIZONTAL);
    }

    // 给表格等内容区分配横向和纵向剩余空间，防止初始尺寸被大结果撑开。
    // Give tables the remaining width and height while bounding their initial size for large result sets.
    public static void addContent(JPanel panel, JComponent component, int row) {
        Dimension preferred = component.getPreferredSize();
        component.setPreferredSize(new Dimension(
                Math.max(JBUI.scale(420), Math.min(JBUI.scale(720), preferred.width)),
                Math.max(JBUI.scale(100), Math.min(JBUI.scale(230), preferred.height))));
        place(panel, component, 0, row, GridBagConstraints.REMAINDER, GridBagConstraints.BOTH);
    }

    private static void place(JPanel panel, JComponent component, int column, int row, int span, int fill) {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = column;
        constraints.gridy = row;
        constraints.gridwidth = span;
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = JBUI.insets(3, 4);
        constraints.fill = fill;
        constraints.weightx = fill == GridBagConstraints.NONE ? 0 : 1;
        constraints.weighty = fill == GridBagConstraints.BOTH ? 1 : 0;
        panel.add(component, constraints);
    }

    private GridBagConstraints constraints() {
        GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.gridx = 0;
        constraints.anchor = GridBagConstraints.LINE_START;
        constraints.insets = JBUI.insets(3, 4);
        return constraints;
    }
}
