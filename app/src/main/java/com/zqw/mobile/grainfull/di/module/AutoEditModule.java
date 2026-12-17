package com.zqw.mobile.grainfull.di.module;

import com.jess.arms.di.scope.ActivityScope;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditContract;
import com.zqw.mobile.grainfull.mvp.model.AutoEditModel;

import dagger.Binds;
import dagger.Module;

/**
 * ================================================
 * Description:影片自动编辑 - 素材选择
 * ================================================
 */
@Module
public abstract class AutoEditModule {

    @Binds
    abstract AutoEditContract.Model bindAutoEditModel(AutoEditModel model);
}
