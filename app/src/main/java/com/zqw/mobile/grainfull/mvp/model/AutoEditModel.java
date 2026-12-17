package com.zqw.mobile.grainfull.mvp.model;

import android.app.Application;

import com.google.gson.Gson;
import com.jess.arms.di.scope.ActivityScope;
import com.jess.arms.integration.IRepositoryManager;
import com.jess.arms.mvp.BaseModel;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditContract;
import com.zqw.mobile.grainfull.mvp.model.autoedit.VideoRepository;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.util.List;

import javax.inject.Inject;

import io.reactivex.Observable;
import io.reactivex.schedulers.Schedulers;

/**
 * ================================================
 * Description:影片自动编辑 - 素材数据层
 * ================================================
 */
@ActivityScope
public class AutoEditModel extends BaseModel implements AutoEditContract.Model {
    @Inject
    Gson mGson;
    @Inject
    Application mApplication;

    @Inject
    public AutoEditModel(IRepositoryManager repositoryManager) {
        super(repositoryManager);
    }

    @Override
    public Observable<List<VideoClip>> loadVideos() {
        return Observable.fromCallable(() -> VideoRepository.loadVideos(mApplication))
                .subscribeOn(Schedulers.io());
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        this.mGson = null;
        this.mApplication = null;
    }
}
