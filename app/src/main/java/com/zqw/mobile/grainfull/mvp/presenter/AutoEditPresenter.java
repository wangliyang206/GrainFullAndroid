package com.zqw.mobile.grainfull.mvp.presenter;

import android.app.Application;

import com.jess.arms.di.scope.ActivityScope;
import com.jess.arms.http.imageloader.ImageLoader;
import com.jess.arms.integration.AppManager;
import com.jess.arms.mvp.BasePresenter;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditContract;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.util.List;

import javax.inject.Inject;

import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;
import me.jessyan.rxerrorhandler.core.RxErrorHandler;
import me.jessyan.rxerrorhandler.handler.ErrorHandleSubscriber;

/**
 * ================================================
 * Description:影片自动编辑 - 素材选择
 * ================================================
 */
@ActivityScope
public class AutoEditPresenter extends BasePresenter<AutoEditContract.Model, AutoEditContract.View> {
    @Inject
    RxErrorHandler mErrorHandler;
    @Inject
    Application mApplication;
    @Inject
    ImageLoader mImageLoader;
    @Inject
    AppManager mAppManager;

    @Inject
    public AutoEditPresenter(AutoEditContract.Model model, AutoEditContract.View rootView) {
        super(model, rootView);
    }

    /**
     * 读取本机视频素材
     */
    public void loadVideos() {
        mModel.loadVideos()
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(new ErrorHandleSubscriber<List<VideoClip>>(mErrorHandler) {
                    @Override
                    public void onNext(List<VideoClip> clips) {
                        if (mRootView != null) {
                            mRootView.onVideoLoaded(clips);
                        }
                    }
                });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        this.mErrorHandler = null;
        this.mAppManager = null;
        this.mImageLoader = null;
        this.mApplication = null;
    }
}
