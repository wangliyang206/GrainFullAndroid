package com.zqw.mobile.grainfull.di.component;

import com.jess.arms.di.component.AppComponent;
import com.jess.arms.di.scope.ActivityScope;
import com.zqw.mobile.grainfull.di.module.AutoEditModule;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditContract;
import com.zqw.mobile.grainfull.mvp.ui.activity.AutoEditActivity;

import dagger.BindsInstance;
import dagger.Component;

/**
 * ================================================
 * Description:影片自动编辑 - 素材选择
 * ================================================
 */
@ActivityScope
@Component(modules = AutoEditModule.class, dependencies = AppComponent.class)
public interface AutoEditComponent {

    void inject(AutoEditActivity activity);

    @Component.Builder
    interface Builder {
        @BindsInstance
        AutoEditComponent.Builder view(AutoEditContract.View view);

        AutoEditComponent.Builder appComponent(AppComponent appComponent);

        AutoEditComponent build();
    }
}
