package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;

import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.util.ArrayList;
import java.util.List;

/**
 * Description:读取本机视频素材
 */
public class VideoRepository {

    /** DJI 规则: 单段素材不得小于 6 秒 */
    public static final long MIN_CLIP_MS = 6000L;

    public static List<VideoClip> loadVideos(Context context) {
        List<VideoClip> list = new ArrayList<>();
        Uri uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] projection = new String[]{
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DATE_ADDED
        };
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(uri, projection,
                    MediaStore.Video.Media.DURATION + ">=?",
                    new String[]{String.valueOf(MIN_CLIP_MS)},
                    MediaStore.Video.Media.DATE_ADDED + " DESC");
            if (cursor != null) {
                int idIdx = cursor.getColumnIndex(MediaStore.Video.Media._ID);
                int nameIdx = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME);
                int durIdx = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
                int wIdx = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH);
                int hIdx = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT);
                int dateIdx = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED);
                while (cursor.moveToNext() && list.size() < 300) {
                    Uri videoUri = ContentUris.withAppendedId(uri, cursor.getLong(idIdx));
                    VideoClip clip = new VideoClip(videoUri);
                    clip.name = cursor.getString(nameIdx);
                    clip.durationMs = cursor.getLong(durIdx);
                    clip.width = cursor.getInt(wIdx);
                    clip.height = cursor.getInt(hIdx);
                    clip.dateAdded = cursor.getLong(dateIdx);
                    list.add(clip);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return list;
    }
}
