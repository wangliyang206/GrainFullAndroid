package com.zqw.mobile.grainfull.di.module;

import com.jess.arms.di.scope.ActivityScope;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditPreviewContract;
import com.zqw.mobile.grainfull.mvp.model.AutoEditPreviewModel;

import dagger.Binds;
import dagger.Module;

/**
 * ================================================
 * Description:影片自动编辑 - 预览与导出
 * ================================================
 */
@Module
public abstract class AutoEditPreviewModule {

    @Binds
    abstract AutoEditPreviewContract.Model bindAutoEditPreviewModel(AutoEditPreviewModel model);
}
