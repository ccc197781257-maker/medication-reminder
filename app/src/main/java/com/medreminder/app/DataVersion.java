package com.medreminder.app;

/**
 * 数据版本号。
 *
 * 各页面每次 onResume 都 removeAllViews 再重建，切页时等于把几百个 View 重造一遍，
 * 所以切换会顿。这里用一个全局计数器标记「数据有没有变过」：
 * 写入后 bump()，页面渲染后记住当前值，下次切回来版本没变就直接跳过重绘。
 */
public class DataVersion {

    private static int version = 1;

    public static synchronized int get() {
        return version;
    }

    public static synchronized void bump() {
        version++;
    }
}
