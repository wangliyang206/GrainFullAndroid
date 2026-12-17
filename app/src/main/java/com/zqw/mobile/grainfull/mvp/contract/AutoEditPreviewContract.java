package com.zqw.mobile.grainfull.mvp.contract;

import com.jess.arms.mvp.IModel;
import com.jess.arms.mvp.IView;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditExporter;
import com.zqw.mobile.grainfull.mvp.model.autoedit.MusicLibrary;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.io.File;
import java.util.List;

import io.reactivex.Observable;

/**
 * ================================================
 * Description:影片自动编辑 - 预览与导出
 * ================================================
 */
public interface AutoEditPreviewContract {

    interface View extends IView {
        /** 精华识别完成 */
        void onClipsAnalyzed(List<VideoClip> clips);

        /** 时间轴构建完成 */
        void onProjectBuilt(AutoEditProject project, int excluded, boolean regenerate);

        /** 导出进度 */
        void onExportProgress(int percent, String message);

        /** 导出成功 */
        void onExportSuccess(File file);

        /** 导出失败 */
        void onExportFailed(String message);
    }

    interface Model extends IModel {
        /** 识别素材中的精华片段 */
        Observable<List<VideoClip>> analyzeClips(List<String> uris);

        /** 按风格与种子构建自动编辑时间轴 */
        AutoEditProject buildProject(List<VideoClip> clips, AutoEditStyle style, long seed, int[] excluded);

        /** 导出成片 */
        void export(AutoEditProject project, File output, AutoEditExporter.Listener listener);

        /** 取消导出 */
        void cancelExport();

        /** 分析新音乐并按真实节拍重建时间轴 */
        Observable<AutoEditProject> changeMusic(List<VideoClip> clips, AutoEditStyle style,
                                                long seed, String musicUri);

        /** 切换到曲库中的内置曲目（按曲目节奏模板重建时间轴） */
        AutoEditProject changeMusicTrack(List<VideoClip> clips, AutoEditStyle style,
                                         long seed, MusicLibrary.Track track);

        /** 保存/恢复工程 */
        void saveProject(AutoEditProject project);

        AutoEditProject loadProject();
    }
}
