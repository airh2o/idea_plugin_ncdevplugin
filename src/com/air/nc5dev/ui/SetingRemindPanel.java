package com.air.nc5dev.ui;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

public class SetingRemindPanel extends JPanel {
    public JTextArea textArea_title;
    public JComboBox comboBox_type;
    public JLabel lblNewLabel;
    public JLabel lblNewLabel_1;
    public JComboBox comboBox_timeUnit;
    public JLabel lblNewLabel_2;
    public JTextField textField_time;
    public JLabel lblNewLabel_3;
    public JTextArea textArea_msg;
    public JLabel lblNewLabel_4;

    /**
     * Create the panel.
     */
    public SetingRemindPanel() {

        initComponents();
    }

    private void initComponents() {
        // 按设置顺序布置提醒选项，标题和正文分别滚动以容纳长文本。
        // Lay out reminders in configuration order and give the title and body independent scrolling for long text.
        DialogForm.install(this);

        this.textArea_title = new JTextArea();
        this.textArea_title.setText("起来走走吧!");
        DialogForm.addContent(this, new JScrollPane(this.textArea_title), 4);

        this.comboBox_type = new JComboBox();
        this.comboBox_type.setModel(new DefaultComboBoxModel(new String[]{"每隔多少时间", "指定某个时间"}));
        this.comboBox_type.setSelectedIndex(0);
        DialogForm.addInput(this, this.comboBox_type, 1, 0, 0);

        this.lblNewLabel = new JLabel("提醒类型:");
        DialogForm.addControl(this, this.lblNewLabel, 0, 0, 1);

        this.lblNewLabel_1 = new JLabel("循环时间单位:");
        DialogForm.addControl(this, this.lblNewLabel_1, 0, 1, 1);

        this.comboBox_timeUnit = new JComboBox();
        this.comboBox_timeUnit.setModel(new DefaultComboBoxModel(new String[]{"秒", "分钟", "小时", "天", "周", "月（30 天）",
                "季度（90 天）", "年（365 天）"}));
        this.comboBox_timeUnit.setSelectedIndex(1);
        DialogForm.addInput(this, this.comboBox_timeUnit, 1, 1, 0);

        this.lblNewLabel_2 = new JLabel("循环时间长度:");
        DialogForm.addControl(this, this.lblNewLabel_2, 0, 2, 1);

        this.textField_time = new JTextField();
        this.textField_time.setText("30");
        DialogForm.addInput(this, this.textField_time, 1, 2, 0);
        this.textField_time.setColumns(10);

        this.lblNewLabel_3 = new JLabel("提醒标题:");
        DialogForm.addControl(this, this.lblNewLabel_3, 0, 3, 0);

        this.textArea_msg = new JTextArea();
        this.textArea_msg.setText("你坐了 ${minutes} 分钟了！起来走走吧！");
        DialogForm.addContent(this, new JScrollPane(this.textArea_msg), 6);

        this.lblNewLabel_4 = new JLabel("提醒内容:");
        DialogForm.addControl(this, this.lblNewLabel_4, 0, 5, 0);
    }
}
