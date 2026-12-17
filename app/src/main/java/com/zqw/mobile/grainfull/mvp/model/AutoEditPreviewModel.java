package com.zqw.mobile.grainfull.mvp.model;

import android.app.Application;
import android.net.Uri;

import com.google.gson.Gson;
import com.jess.arms.di.scope.ActivityScope;
import com.jess.arms.integration.IRepositoryManager;
import com.jess.arms.mvp.BaseModel;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditPreviewContract;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditEngine;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditExporter;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditProjectStore;
import com.zqw.mobile.grainfull.mvp.model.autoedit.BeatAnalyzer;
import com.zqw.mobile.grainfull.mvp.model.autoedit.MusicAnalyzer;
import com.zqw.mobile.grainfull.mvp.model.autoedit.MusicLibrary;
import com.zqw.mobile.grainfull.mvp.model.autoedit.VideoAnalyzer;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.inject.Inject;

import io.reactivex.Observable;
import io.reactivex.schedulers.Schedulers;

@ActivityScope
public class AutoEditPreviewModel extends BaseModel implements AutoEditPreviewContract.Model {
    @Inject Gson mGson;
    @Inject Application mApplication;

    private final ExecutorService mExportExecutor = Executors.newSingleThreadExecutor();
    private volatile AutoEditExporter mCurrentExport;

    @Inject
    public AutoEditPreviewModel(IRepositoryManager repositoryManager) {
        super(repositoryManager);
    }

    @Override
    public Observable<List<VideoClip>> analyzeClips(List<String> uris) {
        return Observable.fromCallable(() -> {
            List<VideoClip> clips = new ArrayList<>();
            for (String uri : uris) {
                VideoClip clip = new VideoClip(Uri.parse(uri));
                VideoAnalyzer.Result result = VideoAnalyzer.analyze(mApplication, clip);
                if (!result.ok) continue;
                VideoAnalyzer.buildThumbnail(mApplication, clip);
                clips.add(clip);
            }
            return clips;
        }).subscribeOn(Schedulers.io());
    }

    @Override
    public AutoEditProject buildProject(List<VideoClip> clips, AutoEditStyle style, long seed, int[] excluded) {
        AutoEditEngine.BuildResult result = AutoEditEngine.build(clips, style, seed);
        if (excluded != null && excluded.length > 0) excluded[0] = result.excluded + result.truncated;
        return result.project;
    }

    @Override
    public void export(AutoEditProject project, File output, AutoEditExporter.Listener listener) {
        cancelExport();
        AutoEditExporter exporter = new AutoEditExporter();
        mCurrentExport = exporter;
        mExportExecutor.execute(() -> exporter.export(mApplication, project, output, listener));
    }

    @Override
    public void cancelExport() {
        AutoEditExporter exporter = mCurrentExport;
        if (exporter != null) exporter.cancel();
    }

    @Override
    public Observable<AutoEditProject> changeMusic(List<VideoClip> clips, AutoEditStyle style,
                                                   long seed, String musicUri) {
        return Observable.fromCallable(() -> {
            Uri uri = musicUri == null || musicUri.isEmpty() ? null : Uri.parse(musicUri);
            BeatAnalyzer.Result beat = MusicAnalyzer.analyze(mApplication, uri, style.musicResId);
            AutoEditProject project = AutoEditEngine.build(clips, style, seed, beat).project;
            project.musicUri = musicUri;
            if (uri != null) project.musicResId = 0;
            return project;
        }).subscribeOn(Schedulers.io());
    }

    @Override
    public AutoEditProject changeMusicTrack(List<VideoClip> clips, AutoEditStyle style,
                                            long seed, MusicLibrary.Track track) {
        if (track == null) return null;
        // 内置曲目按曲目绑定的 BPM 与节奏模板重建，不扫描音频（内置素材节奏已知）。
        BeatAnalyzer.Result beat = new BeatAnalyzer.Result(track.bpm, 0, 0.5);
        AutoEditProject project = AutoEditEngine.build(clips, style, seed, beat,
                track.rhythmScheme).project;
        project.musicResId = track.musicResId;
        project.musicUri = null;
        return project;
    }

    @Override
    public void saveProject(AutoEditProject project) {
        AutoEditProjectStore.save(mApplication, mGson, project);
    }

    @Override
    public AutoEditProject loadProject() {
        return AutoEditProjectStore.load(mApplication, mGson);
    }

    @Override
    public void onDestroy() {
        cancelExport();
        mExportExecutor.shutdownNow();
        mCurrentExport = null;
        super.onDestroy();
        this.mGson = null;
        this.mApplication = null;
    }
}
