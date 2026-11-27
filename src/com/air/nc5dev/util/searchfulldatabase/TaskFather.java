package com.air.nc5dev.util.searchfulldatabase;

import com.air.nc5dev.util.ExceptionUtil;
import com.air.nc5dev.util.IoUtil;
import com.air.nc5dev.util.StringUtil;
import com.air.nc5dev.util.idea.LogUtil;
import lombok.Data;

import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 创建执行搜索的线程工具类
 *
 * @author Air
 * @date 2018年11月21日14:38:39
 * @since v1
 */
@Data
public class TaskFather {
    /**
     * 开始搜索
     */
    public void start() {
        //先查询出所有的表
        Connection conn = null;
        Statement st = null;
        ResultSet rs = null;
        try {
            if (StringUtil.isBlank(config.getTableListSql())
                    || StringUtil.isBlank(config.getKey())
                    || config.indicator.isCanceled()) {
                config.getDialog().getButton_Search().setText("开始搜索");
                return;
            }
            final String input = config.getKey();
            DbConnectionFactory dbConnectionFactory = new DbConnectionFactory();
            conn = dbConnectionFactory.getConnection(config.getDataSource(), config.indicator);
            st = conn.createStatement();
            String sql = config.getTableListSql();
            if (StringUtil.isBlank(sql)) {
                finalshError("查询表名SQL语句错误!");
                return;
            }
            rs = st.executeQuery(sql);
            ArrayList<String> tabs = new ArrayList<>(500);
            while (rs.next() && !config.indicator.isCanceled()) {
                tabs.add(rs.getString(1));
            }
            if (tabs.size() < 1 || config.indicator.isCanceled()) {
                finalshError("数据库没有任何用户表!");
                return;
            }
            results.clear();
            updateTable();
            isStop = false;

            results.clear();
            total.set(0);
            config.getDialog().getThreadProgressBar().setValue(0);
            config.getDialog().getThreadProgressBar().setMaximum(tabs.size());
            String msg = String.format("进度: %s / %s, %s ", 0, tabs.size(), 0);
            //  config.getDialog().getThreadProgressBar().setString(msg);
            setMsg(msg);

            int threadMax = config.getThreadNum();
            calcSingleThreadTabNum(tabs.size(), threadMax);
            dbConnectionFactory.setMax(5);

            final AtomicInteger threadNum = new AtomicInteger(0);
            threadPool = new ThreadPoolExecutor(totalThread
                    , totalThread + 1
                    , 0L
                    , TimeUnit.MILLISECONDS
                    , new LinkedBlockingQueue<>(totalThread)
                    , r -> new Thread(r, "Search_Database_Full_thread_" + threadNum.incrementAndGet()));
            //开始实例化线程进行查询
            ArrayList<ArrayList<String>> threadsTabs = new ArrayList<>(totalThread);
            ArrayList<String> threadTabs;
            for (int i = 0; i < totalThread; i++) {
                if (config.indicator.isCanceled()) {
                    return;
                }

                threadTabs = new ArrayList<>(singleThreadTabNum);
                int index = i * singleThreadTabNum;
                if (index < tabs.size()) {
                    for (int x = 0; x < singleThreadTabNum; x++) {
                        if (index < tabs.size()) {
                            threadTabs.add(tabs.get(index++));
                        } else {
                            break;
                        }
                    }
                }
                threadsTabs.add(threadTabs);
            }
            // 待处理任务计数：每个线程任务结束减一，归零即整批搜索结束。
            // Track pending tasks so completion is decided by workers, not by the submit loop.
            pendingTasks.set(threadsTabs.size());
            threadsTabs.stream().forEach(threadTableNameList -> {
                if (config.indicator.isCanceled()) {
                    pendingTasks.decrementAndGet();
                    return;
                }
                TableDao dao = new TableDao(this, threadTableNameList);
                dao.setFast(config.isFastQuery());
                threadPool.execute(() -> {
                    try {
                        dao.queryTableAllColumn(input);
                    } finally {
                        // 任务结束减一；不要在提交循环 finally 里 stopAll()，否则
                        // isStop 会先于 TableDao 的循环判断置真，导致任务刚启动就 break。
                        // Decrement on completion; never stopAll() in the submit loop's finally,
                        // which would set isStop before workers even start and make them break out.
                        taskFinished();
                    }
                });
            });
            threadPool.shutdown();
            setMsg("当前正在搜索中线程数: " + threadPool.getActiveCount());
        } catch (Throwable e) {
            finalshError("发生错误终止搜索: " + ExceptionUtil.stacktraceToString(e, 25));
            e.printStackTrace();
        } finally {
            // 只关闭本地读取表清单的资源；搜索完成由 taskFinished()/checkState() 负责，
            // 不能在此 stopAll()，否则 isStop 提前置真使异步任务被 TableDao 跳过。
            // Only close the local statement resources here; completion is handled by workers.
            IoUtil.close(rs);
            IoUtil.close(st);
        }
    }

    /**
     * 单个工作线程结束：递减待处理计数，全部完成后统一收尾。
     * A worker finished: decrement pending count and finalize once all are done.
     */
    private void taskFinished() {
        int left = pendingTasks.decrementAndGet();
        setMsg("当前正在搜索中线程数: " + (threadPool == null ? 0 : threadPool.getActiveCount()));
        if (left <= 0) {
            finishSearch("所有线程已完成, 搜索完成!");
        }
    }

    /**
     * 统一收尾：恢复按钮/进度条、清空任务引用、刷新结果表。只执行一次。
     * Single finalization: restore UI, clear task reference and refresh results, executed once.
     */
    private void finishSearch(String msg) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        finalsh(msg);
        JProgressBar bar = config.getDialog().getThreadProgressBar();
        bar.setValue(bar.getMaximum());
        config.getDialog().getButton_Search().setEnabled(true);
        config.getDialog().getButton_Search().setText("开始搜索");
        config.getDialog().getTaskFatherAtomicReference().set(null);
        // 结束时强制刷新一次，确保节流期间的最后几条结果也落到表格。
        // Force one final refresh so the last throttled results reach the table.
        flushTable();
    }

    /**
     * 开始搜索
     */
    public void syncRun() {
        //先查询出所有的表
        try {
            if (StringUtil.isBlank(config.getTableListSql())
                    || StringUtil.isBlank(config.getKey())) {
                config.getDialog().getButton_Search().setText("开始搜索");
                return;
            }
            final String input = config.getKey();
            DbConnectionFactory dbConnectionFactory = new DbConnectionFactory();
            Connection conn = dbConnectionFactory.getConnection(config.getDataSource(), config.indicator);
            Statement st = conn.createStatement();
            String sql = config.getTableListSql();
            if (StringUtil.isBlank(sql)) {
                finalshError("查询表名SQL语句错误!");
                return;
            }
            ResultSet rs = st.executeQuery(sql);
            ArrayList<String> tabs = new ArrayList<>(500);
            while (rs.next()) {
                tabs.add(rs.getString(1));
            }
            if (tabs.size() < 1) {
                finalshError("数据库没有任何用户表!");
                return;
            }
            results.clear();
            updateTable();
            isStop = false;

            results.clear();
            total.set(0);
            config.getDialog().getThreadProgressBar().setValue(0);
            config.getDialog().getThreadProgressBar().setMaximum(tabs.size());
            String msg = String.format("进度: %s / %s, %s ", 0, tabs.size(), 0);
            //  config.getDialog().getThreadProgressBar().setString(msg);
            setMsg(msg);

            dbConnectionFactory.setMax(5);

            TableDao dao = new TableDao(this, tabs);
            dao.setFast(config.isFastQuery());
            dao.setConfig(config);
            dao.queryTableAllColumn(input);
            // 同步模式直接统一收尾，不再依赖 stopAll()+checkState() 的组合。
            // Sync mode finalizes directly instead of relying on stopAll()+checkState().
            finishSearch("搜索结束");
        } catch (Throwable e) {
            finalshError("发生错误终止搜索: " + ExceptionUtil.stacktraceToString(e, 25));
            e.printStackTrace();
        }
    }

    public void finalsh(String msg) {
        setMsg(msg);
    }

    public void finalshError(String msg) {
        setMsg(msg);
        LogUtil.error(msg);
        stopAll();
    }

    /**
     * 由 UI 的看门线程周期调用，仅负责检测用户取消。真正的完成收尾由 taskFinished()/finishSearch() 处理。
     * Called periodically by the UI watchdog; only detects user cancellation.
     * Actual completion is finalized by taskFinished()/finishSearch().
     */
    public void checkState() {
        if (config.indicator.isCanceled() && !isStop) {
            setMsg("正在停止搜索...");
            stopAll();
        }
    }

    /**
     * 计算 一共需要多少个进程, 每个进程分配多少数量
     *
     * @param size
     * @param threadMax
     */
    private void calcSingleThreadTabNum(int size, int threadMax) {
        totalThread = threadMax;
        if (size <= threadMax) {
            singleThreadTabNum = 1;
            totalThread = size;
        }
        int cf = size / threadMax;
        if (cf * threadMax == size) {
            singleThreadTabNum = cf;
        } else {
            int moreEechThread = ((size - (cf * threadMax)) / threadMax);
            moreEechThread = moreEechThread == 0 ? 1 : moreEechThread + 1;
            singleThreadTabNum = cf + moreEechThread;
        }
    }

    /**
     * 终止所有搜索线程
     */
    public void stopAll() {
        isStop = true;
        if (threadPool != null && !threadPool.isShutdown()) {
            threadPool.shutdownNow();
        }
        // 用户主动停止也要恢复 UI 并清空任务引用，否则按钮卡在“停止搜索”、无法再次开始。
        // User stop must also restore UI and clear the task reference, otherwise the button stays stuck.
        finishSearch("搜索已停止");
    }

    public boolean isStop() {
        return isStop;
    }

    /**
     * 添加一个搜索结果
     *
     * @param re
     */
    public synchronized void addSearchResult(SearchResultVO re) {
        results.add(re);
        int hit = this.total.incrementAndGet();
        String msg = String.format("已命中 %s 条, 表:%s 列:%s", hit, re.getTable(), re.getField());
        setMsg(msg);
        config.getDialog().updateStatus("命中 " + hit + " 条");
        // 不再每条都全量重建结果表（N 条命中 = O(N²) 重建）。改为节流批量刷新。
        // Avoid rebuilding the whole result table on every hit (O(N^2)); throttle instead.
        flushThrottled();
    }

    /**
     * 根据搜索结果 更新表格UI
     */
    public void updateTable() {
        config.getDialog().setSelectTableDatas(getResults());
    }

    /**
     * 节流刷新：最多每 REFRESH_INTERVAL_MS 刷一次表，避免命中很多时反复全量重建表格。
     * 结局时由 flushTable() 强制补刷一次，保证最后的结果也显示。
     * Throttled table refresh: rebuild at most once per interval; finalization forces a last refresh.
     */
    private static final int REFRESH_INTERVAL_MS = 250;
    private volatile long lastFlushTime = 0;
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);

    void flushThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastFlushTime >= REFRESH_INTERVAL_MS) {
            lastFlushTime = now;
            updateTable();
        } else if (flushScheduled.compareAndSet(false, true)) {
            // 用 Swing Timer 延时补刷，不在 EDT 里 sleep（会卡界面）。
            // Schedule the trailing refresh with a Swing Timer; never sleep on the EDT.
            javax.swing.Timer timer = new javax.swing.Timer(REFRESH_INTERVAL_MS, e -> {
                flushScheduled.set(false);
                lastFlushTime = System.currentTimeMillis();
                updateTable();
            });
            timer.setRepeats(false);
            timer.start();
        }
    }

    /**
     * 强制立即刷新结果表（搜索收尾时调用）。
     */
    void flushTable() {
        lastFlushTime = System.currentTimeMillis();
        updateTable();
    }

    public void setMsg(String msg) {
        // threadProgressBar.setString(msg);
        config.getIndicator().setText(msg);
        SwingUtilities.invokeLater(() -> config.getDialog().getTextArea_msg().append("\n" + msg));
    }

    public TaskFather(SearchFullDatabaseConfigVO config) {
        this.config = config;
        this.results = new CopyOnWriteArrayList<>();
    }

    private SearchFullDatabaseConfigVO config;
    private int singleThreadTabNum = 1;
    private int totalThread = 1;
    private ThreadPoolExecutor threadPool;
    private List<SearchResultVO> results;
    private volatile boolean isStop = false;
    AtomicInteger total = new AtomicInteger(0);
    /**
     * 待完成的工作线程数；归零表示整批搜索结束。
     */
    private final AtomicInteger pendingTasks = new AtomicInteger(0);
    /**
     * 保证 finishSearch 只执行一次。
     */
    private final AtomicBoolean finished = new AtomicBoolean(false);
}
