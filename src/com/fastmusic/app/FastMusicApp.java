package com.fastmusic.app;

import android.app.Application;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * 第八十一轮：全局崩溃记录器。
 * 部分车机 ROM（鼎微 TS10S 等）无法直接连电脑看 logcat，崩溃时把堆栈写到应用外部目录 crash_last.txt，
 * 便于定位到底缺什么系统能力/哪个界面崩溃。
 */
public class FastMusicApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable ex) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("time=" + System.currentTimeMillis());
                    pw.println("device=" + Build.MANUFACTURER + " " + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT);
                    pw.println("thread=" + (thread == null ? "" : thread.getName()));
                    if (ex != null) ex.printStackTrace(pw);
                    pw.flush();
                    String text = sw.toString();
                    Log.e("FastMusicCrash", text);
                    File dir = getExternalFilesDir(null);
                    if (dir == null) dir = getFilesDir();
                    File f = new File(dir, "crash_last.txt");
                    FileOutputStream fos = new FileOutputStream(f, false);
                    fos.write(text.getBytes("UTF-8"));
                    fos.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(thread, ex);
            }
        });
    }
}