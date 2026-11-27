package org.tangsu.mstsc.ui;

import lombok.Data;
import org.tangsu.mstsc.service.MstscEntitServiceImpl;

import javax.swing.*;
import java.sql.SQLException;

@Data
public class MainWindow extends JFrame {
    MainPanel mainPanel;
    volatile MstscEntitServiceImpl mstscEntitService;

    public MainWindow() throws Exception {
        init();
    }

    public void init() throws Exception {
        mstscEntitService = new MstscEntitServiceImpl(null);

        mainPanel = new MainPanel(mstscEntitService);
        setTitle("MSTSC远程连接工具 V1");
        setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        setContentPane(mainPanel);
        // 先按内容计算窗口尺寸，再定位到屏幕中央，避免沿用固定坐标。
        // Size the window to its contents before centering it instead of using fixed coordinates.
        pack();
        setLocationRelativeTo(null);
        setVisible(true);

    }

    public void loadDatas() throws SQLException, InstantiationException, IllegalAccessException {
        mainPanel.loadDatas();
    }

}
