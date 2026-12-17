package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.content.Context;

import com.google.gson.Gson;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

/** 自动编辑工程本地持久化。 */
public final class AutoEditProjectStore {
    private static final String FILE_NAME = "autoedit_project.json";

    private AutoEditProjectStore() {
    }

    public static synchronized void save(Context context, Gson gson, AutoEditProject project) {
        if (project == null) {
            return;
        }
        File file = new File(context.getFilesDir(), FILE_NAME);
        File temp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            gson.toJson(project, writer);
            writer.flush();
            if (file.exists() && !file.delete()) {
                throw new IllegalStateException("无法替换旧工程");
            }
            if (!temp.renameTo(file)) {
                throw new IllegalStateException("无法保存工程");
            }
        } catch (Exception ignored) {
            // 持久化失败不应打断编辑，下次仍可重新生成。
            temp.delete();
        }
    }

    public static synchronized AutoEditProject load(Context context, Gson gson) {
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.exists()) {
            return null;
        }
        try (InputStreamReader reader = new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8)) {
            AutoEditProject project = gson.fromJson(reader, AutoEditProject.class);
            if (project != null) {
                if (project.openingText == null) {
                    project.openingText = "旅行漫记";
                }
                if (project.filterColor == 0) {
                    project.filterColor = project.effectiveFilterColor();
                }
                if (project.transitionMs <= 0) {
                    project.transitionMs = 450L;
                }
                if (project.schemeName == null) {
                    project.schemeName = "原序顺剪";
                }
                if (project.rhythmName == null) {
                    project.rhythmName = "稳定节奏";
                }
            }
            return project;
        } catch (Exception e) {
            return null;
        }
    }
}
