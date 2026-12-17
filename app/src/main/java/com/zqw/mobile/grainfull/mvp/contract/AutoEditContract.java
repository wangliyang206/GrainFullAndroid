package com.zqw.mobile.grainfull.mvp.contract;

import com.jess.arms.mvp.IModel;
import com.jess.arms.mvp.IView;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;

import java.util.List;

import io.reactivex.Observable;

/**
 * ================================================
 * Description:影片自动编辑 - 素材选择
 * ================================================
 */
public interface AutoEditContract {

    interface View extends IView {
        /** 素材读取完成 */
        void onVideoLoaded(List<VideoClip> clips);
    }

    interface Model extends IModel {
        /** 读取本机视频素材 */
        Observable<List<VideoClip>> loadVideos();
    }
}
