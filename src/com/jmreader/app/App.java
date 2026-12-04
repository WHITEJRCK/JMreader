package com.jmreader.app;

import android.app.Application;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 记录未捕获异常，方便没有 logcat 时排查；下次启动会把内容显示出来。 */
public class App extends Application {

    /** 应用私有外部目录：/sdcard/Android/data/com.jmreader.app/files */
    static File baseDir;
    static File logFile;
    static android.content.Context appCtx;

    @Override
    public void onCreate() {
        super.onCreate();
        appCtx = this;
        baseDir = getExternalFilesDir(null);
        if (baseDir == null) baseDir = getFilesDir();
        if (!baseDir.exists()) baseDir.mkdirs();
        logFile = new File(baseDir, "crash.txt");

        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                PrintWriter pw = new PrintWriter(sw);
                pw.println("==== " + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
                        .format(new Date()) + "  thread=" + t.getName());
                e.printStackTrace(pw);
                pw.flush();
                FileOutputStream fos = new FileOutputStream(logFile, true);
                fos.write(sw.toString().getBytes("UTF-8"));
                fos.close();
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    /** 读回崩溃日志（读不到返回 null）。 */
    static String readCrashLog() {
        if (logFile == null || !logFile.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(logFile);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            String s = new String(bos.toByteArray(), "UTF-8");
            logFile.delete();
            return s.length() > 6000 ? s.substring(0, 6000) : s;
        } catch (Throwable e) {
            return null;
        }
    }
}
