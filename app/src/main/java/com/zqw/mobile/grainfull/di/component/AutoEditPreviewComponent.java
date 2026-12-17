package com.zqw.mobile.grainfull.di.component;

import com.jess.arms.di.component.AppComponent;
import com.jess.arms.di.scope.ActivityScope;
import com.zqw.mobile.grainfull.di.module.AutoEditPreviewModule;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditPreviewContract;
import com.zqw.mobile.grainfull.mvp.ui.activity.AutoEditPreviewActivity;

import dagger.BindsInstance;
import dagger.Component;

/**
 * ================================================
 * Description:影片自动编辑 - 预览与导出
 * ================================================
 */
@ActivityScope
@Component(modules = AutoEditPreviewModule.class, dependencies = AppComponent.class)
public interface AutoEditPreviewComponent {

    void inject(AutoEditPreviewActivity activity);

    @Component.Builder
    interface Builder {
        @BindsInstance
        AutoEditPreviewComponent.Builder view(AutoEditPreviewContract.View view);

        AutoEditPreviewComponent.Builder appComponent(AppComponent appComponent);

        AutoEditPreviewComponent build();
    }
}
