package com.zqw.mobile.grainfull.mvp.presenter;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import com.jess.arms.di.scope.ActivityScope;
import com.jess.arms.http.imageloader.ImageLoader;
import com.jess.arms.integration.AppManager;
import com.jess.arms.mvp.BasePresenter;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditPreviewContract;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditExporter;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.io.File;
import java.util.List;

import javax.inject.Inject;

import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import me.jessyan.rxerrorhandler.core.RxErrorHandler;
import me.jessyan.rxerrorhandler.handler.ErrorHandleSubscriber;

@ActivityScope
public class AutoEditPreviewPresenter
        extends BasePresenter<AutoEditPreviewContract.Model, AutoEditPreviewContract.View> {
    @Inject RxErrorHandler mErrorHandler;
    @Inject Application mApplication;
    @Inject ImageLoader mImageLoader;
    @Inject AppManager mAppManager;

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final CompositeDisposable mDisposables = new CompositeDisposable();

    @Inject
    public AutoEditPreviewPresenter(AutoEditPreviewContract.Model model,
                                    AutoEditPreviewContract.View rootView) {
        super(model, rootView);
    }

    public void analyzeClips(List<String> uris) {
        mModel.analyzeClips(uris)
                .doOnSubscribe(mDisposables::add)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(new ErrorHandleSubscriber<List<VideoClip>>(mErrorHandler) {
                    @Override public void onNext(List<VideoClip> clips) {
                        if (mRootView != null) mRootView.onClipsAnalyzed(clips);
                    }
                });
    }

    public void buildProject(List<VideoClip> clips, AutoEditStyle style, long seed, boolean regenerate) {
        int[] excluded = new int[]{0};
        AutoEditProject project = mModel.buildProject(clips, style, seed, excluded);
        if (mRootView != null) mRootView.onProjectBuilt(project, excluded[0], regenerate);
    }

    public void changeMusic(List<VideoClip> clips, AutoEditStyle style, long seed, String musicUri) {
        mModel.changeMusic(clips, style, seed, musicUri)
                .doOnSubscribe(mDisposables::add)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(new ErrorHandleSubscriber<AutoEditProject>(mErrorHandler) {
                    @Override public void onNext(AutoEditProject project) {
                        if (mRootView != null) mRootView.onProjectBuilt(project, 0, false);
                    }
                });
    }

    public AutoEditProject changeMusicTrack(List<VideoClip> clips, AutoEditStyle style, long seed,
                                            com.zqw.mobile.grainfull.mvp.model.autoedit.MusicLibrary.Track track) {
        return mModel.changeMusicTrack(clips, style, seed, track);
    }

    public void export(AutoEditProject project, File output) {
        mModel.export(project, output, new AutoEditExporter.Listener() {
            @Override public void onProgress(int percent, String message) {
                mMainHandler.post(() -> {
                    if (mRootView != null) mRootView.onExportProgress(percent, message);
                });
            }
            @Override public void onSuccess(File file) {
                mMainHandler.post(() -> {
                    if (mRootView != null) mRootView.onExportSuccess(file);
                });
            }
            @Override public void onError(String message) {
                mMainHandler.post(() -> {
                    if (mRootView != null) mRootView.onExportFailed(message);
                });
            }
        });
    }

    public void cancelExport() {
        if (mModel != null) mModel.cancelExport();
    }

    public void saveProject(AutoEditProject project) {
        if (mModel != null) mModel.saveProject(project);
    }

    public AutoEditProject loadProject() {
        return mModel == null ? null : mModel.loadProject();
    }

    @Override
    public void onDestroy() {
        mDisposables.dispose();
        cancelExport();
        mMainHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
        this.mErrorHandler = null;
        this.mAppManager = null;
        this.mImageLoader = null;
        this.mApplication = null;
    }
}
