package io.github.dafeiyu.noteask;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.io.IOException;

/** Reads only QQ's new, explicitly saved picture for an active import. */
final class RootlessImages {
    private static final String QQ_PATH = "Pictures/QQ/";
    private static final String QQ_SELECTION = MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=? AND "
        + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
    private static final long OVERRIDE_TIMEOUT_MS = 60_000L;
    private static String pendingUri, pendingName;
    private static long pendingSince;

    private RootlessImages() {}

    static boolean allowed(Context context) {
        String permission = Build.VERSION.SDK_INT >= 33
            ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE;
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /** Return only the maximum QQ picture row id; never retain old album metadata. */
    static long latestId(Context context) throws IOException {
        if (!allowed(context)) throw new IOException("请先允许读取图片，以接收 QQ 保存的图片");
        try (Cursor rows = context.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID}, QQ_SELECTION,
                new String[]{RootlessNotice.QQ, QQ_PATH}, MediaStore.MediaColumns._ID + " DESC")) {
            if (rows == null) throw new IOException("暂时无法查询 QQ 图片保存状态");
            return rows.moveToFirst() ? rows.getLong(0) : 0L;
        } catch (SecurityException error) {
            throw new IOException("读取图片权限已关闭，请重新开启后重试", error);
        }
    }

    /** A new complete image must be the sole QQ save after the recorded baseline. */
    static Uri newSaved(Context context, long baseline, long sinceMs) throws IOException {
        if (baseline < 0 || sinceMs <= 0) throw new IOException("图片接收基准无效，请重新选择文件");
        if (!allowed(context)) throw new IOException("读取图片权限已关闭，请重新开启后重试");
        String selection = QQ_SELECTION + " AND " + MediaStore.MediaColumns._ID + ">? AND "
            + MediaStore.MediaColumns.DATE_ADDED + ">=? AND " + MediaStore.MediaColumns.IS_PENDING + "=0";
        String[] arguments = {RootlessNotice.QQ, QQ_PATH, Long.toString(baseline), Long.toString(sinceMs / 1000L)};
        try (Cursor rows = context.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE},
                selection, arguments, MediaStore.MediaColumns._ID + " ASC")) {
            if (rows == null) throw new IOException("暂时无法查询 QQ 图片保存状态");
            if (!rows.moveToFirst()) return null;
            long id = rows.getLong(0), size = rows.isNull(2) ? 0 : rows.getLong(2);
            String mime = rows.getString(1);
            if (rows.moveToNext()) throw new IOException("QQ 同时保存了多张图片，无法确认对应文件，请手动选择");
            if (size <= 0 || mime == null || !mime.startsWith("image/")) return null;
            return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        } catch (SecurityException error) {
            throw new IOException("读取图片权限已关闭，请重新开启后重试", error);
        }
    }

    /** The original name stays in process memory, never in an externally forgeable Intent extra. */
    static void launch(Context context, Uri uri, String originalName) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("图片地址不可用");
        String providerMime = context.getContentResolver().getType(uri);
        InboxFiles.checkedImageName(originalName, providerMime);
        bindOverride(uri.toString(), originalName, SystemClock.elapsedRealtime());
        try {
            context.startActivity(new Intent(context, FileInboxActivity.class).setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri, providerMime)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (RuntimeException error) {
            consumeOverride(uri.toString(), SystemClock.elapsedRealtime());
            throw new IOException("无法打开图片接收页面", error);
        }
    }

    static String consumeOverride(Uri uri) {
        return consumeOverride(uri == null ? null : uri.toString(), SystemClock.elapsedRealtime());
    }

    // String/time overloads keep the one-shot policy testable without Android objects.
    static synchronized void bindOverride(String uri, String name, long now) throws IOException {
        if (validPending(now)) throw new IOException("上一张图片仍在接收，请稍后重试");
        if (uri == null || uri.isEmpty()) throw new IOException("图片地址不可用");
        InboxFiles.checkedImageName(name, InboxFiles.mime(name));
        pendingUri = uri;
        pendingName = name;
        pendingSince = now;
    }

    static synchronized String consumeOverride(String uri, long now) {
        if (!validPending(now) || uri == null || !uri.equals(pendingUri)) return null;
        String name = pendingName;
        pendingUri = null;
        pendingName = null;
        return name;
    }

    private static boolean validPending(long now) {
        if (pendingUri == null) return false;
        long elapsed = now - pendingSince;
        if (now < pendingSince || elapsed < 0 || elapsed >= OVERRIDE_TIMEOUT_MS) {
            pendingUri = null;
            pendingName = null;
            return false;
        }
        return true;
    }
}
