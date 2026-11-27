package com.air.nc5dev.ui;

import cn.hutool.core.util.StrUtil;
import com.air.nc5dev.util.RemindUtil;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.concurrent.TimeUnit;

/***
 *   设置定时提醒 弹框UI        <br>
 *           <br>
 *           <br>
 *           <br>
 * @author air Email: 209308343@qq.com
 * @date 2019/12/25 0025 15:29
 * @Param
 * @return
 */
public class SetingRemindDialog
        extends DialogWrapper {
    private static final TimeUnit[] UNITS = {TimeUnit.SECONDS, TimeUnit.MINUTES, TimeUnit.HOURS, TimeUnit.DAYS,
            TimeUnit.DAYS, TimeUnit.DAYS, TimeUnit.DAYS, TimeUnit.DAYS};
    private static final long[] MULTIPLIERS = {1, 1, 1, 1, 7, 30, 90, 365};
    private final SetingRemindPanel setingRemindPanel = new SetingRemindPanel();


    public SetingRemindDialog(AnActionEvent event) {
        super(event.getProject());
        init();
        setTitle("设置定时提醒");
        setOKButtonText("设置提醒");
        setCancelButtonText("取消");
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        return setingRemindPanel;
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return setingRemindPanel.textField_time;
    }

    @Override
    protected ValidationInfo doValidate() {
        try {
            long time = duration();
            if (time <= 0 || unit().toMillis(time) > Long.MAX_VALUE - System.currentTimeMillis()) {
                return new ValidationInfo("请输入有效的正整数时长", setingRemindPanel.textField_time);
            }
        } catch (IllegalArgumentException | ArithmeticException error) {
            return new ValidationInfo("请输入有效的正整数时长", setingRemindPanel.textField_time);
        }
        return null;
    }

    private TimeUnit unit() {
        return UNITS[setingRemindPanel.comboBox_timeUnit.getSelectedIndex()];
    }

    // 按界面已提供的单位计算时长，防止周、月、季度和年越界。
    // Convert every listed duration unit so the week, month, quarter, and year options cannot fail by index.
    private long duration() {
        return Math.multiplyExact(Long.parseLong(setingRemindPanel.textField_time.getText().trim()),
                MULTIPLIERS[setingRemindPanel.comboBox_timeUnit.getSelectedIndex()]);
    }

    /***
     *   点击了确认    <br>
     *           <br>
     *           <br>
     * @author air Email: 209308343@qq.com
     * @date 2019/12/25 0025 16:17
     * @Param []
     * @return void
     */
    public void onOK() {
        TimeUnit timeUnit = unit();
        long time = duration();

        String title = setingRemindPanel.textArea_title.getText();
        String msg = StrUtil.replace(setingRemindPanel.textArea_msg.getText()
                , "${minutes}"
                , timeUnit.toMinutes(time) + ""
        );
        msg = StrUtil.replace(msg
                , "${hours}"
                , timeUnit.toHours(time) + ""
        );
        msg = StrUtil.replace(msg
                , "${seconds}"
                , timeUnit.toSeconds(time) + ""
        );

        RemindUtil.add(setingRemindPanel.comboBox_type.getSelectedIndex() == 0, time, timeUnit, title, msg);

        dispose();
    }

    @Nullable
    @Override
    protected String getDimensionServiceKey() {
        return this.getClass().getName();
    }

}
