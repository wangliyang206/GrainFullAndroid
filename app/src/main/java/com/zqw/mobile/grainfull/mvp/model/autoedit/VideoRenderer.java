package com.zqw.mobile.grainfull.mvp.model.autoedit;

import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** 将解码帧绘制到编码器 Surface，并应用裁剪、旋转、滤镜、淡入淡出和标题。 */
final class VideoRenderer {
    private static final int FLOAT_SIZE = 4;

    private EGLDisplay mDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext mContext = EGL14.EGL_NO_CONTEXT;
    private EGLConfig mConfig;
    private EGLSurface mPBuffer = EGL14.EGL_NO_SURFACE;
    private EGLSurface mWindow;
    private int mExternalProgram;
    private int mCompositeProgram;
    private int mOverlayProgram;
    private int mExternalTexture;
    private int mFrameFbo;
    private int mCurrentFrameTexture;
    private int mPreviousFrameTexture;
    private FloatBuffer mVertexBuffer;
    private FloatBuffer mTexBuffer;
    private FloatBuffer mOverlayTexBuffer;

    private int mPositionHandle;
    private int mTexCoordHandle;
    private int mTextureMatrixHandle;
    private int mCropHandle;
    private int mFilterColorHandle;
    private int mFilterOnHandle;
    private int mFilterParamsHandle;
    private int mFadeHandle;
    private int mRotationHandle;

    private int mOverlayPositionHandle;
    private int mOverlayTexCoordHandle;
    private int mOverlayTextureHandle;
    private int mOverlayAlphaHandle;
    private int mOverlayMatrixHandle;

    private int mCompositePositionHandle;
    private int mCompositeTexCoordHandle;
    private int mCurrentTextureHandle;
    private int mPreviousTextureHandle;
    private int mProgressHandle;
    private int mTransitionTypeHandle;

    void create(android.view.Surface encoderSurface, int width, int height,
                Bitmap title, Bitmap watermark) throws Exception {
        mWidth = width;
        mHeight = height;
        mDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (mDisplay == EGL14.EGL_NO_DISPLAY) {
            throw new IllegalStateException("EGL display 不可用");
        }
        int[] version = new int[2];
        if (!EGL14.eglInitialize(mDisplay, version, 0, version, 1)) {
            throw new IllegalStateException("EGL 初始化失败");
        }
        int[] configAttrs = {
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT | EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(mDisplay, configAttrs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            throw new IllegalStateException("没有可用的 EGL 配置");
        }
        mConfig = configs[0];
        int[] contextAttrs = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        mContext = EGL14.eglCreateContext(mDisplay, mConfig, EGL14.EGL_NO_CONTEXT, contextAttrs, 0);
        if (mContext == EGL14.EGL_NO_CONTEXT) {
            throw new IllegalStateException("EGL context 创建失败");
        }
        int[] pbufferAttrs = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
        mPBuffer = EGL14.eglCreatePbufferSurface(mDisplay, mConfig, pbufferAttrs, 0);
        int[] windowAttrs = {EGL14.EGL_NONE};
        mWindow = EGL14.eglCreateWindowSurface(mDisplay, mConfig, encoderSurface, windowAttrs, 0);
        makeCurrent(mWindow);

        mExternalProgram = buildProgram(VERTEX_SHADER, EXTERNAL_FRAGMENT_SHADER);
        mCompositeProgram = buildProgram(COMPOSITE_VERTEX_SHADER, COMPOSITE_FRAGMENT_SHADER);
        mOverlayProgram = buildProgram(OVERLAY_VERTEX_SHADER, OVERLAY_FRAGMENT_SHADER);
        mExternalTexture = createExternalTexture();
        mCurrentFrameTexture = createFrameTexture(width, height);
        mPreviousFrameTexture = createFrameTexture(width, height);
        int[] fbos = new int[1];
        GLES20.glGenFramebuffers(1, fbos, 0);
        mFrameFbo = fbos[0];
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, mFrameFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, mCurrentFrameTexture, 0);
        if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("转场帧缓冲创建失败");
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        int titleTexture = createTexture(title);
        int watermarkTexture = createTexture(watermark);

        mPositionHandle = GLES20.glGetAttribLocation(mExternalProgram, "aPosition");
        mTexCoordHandle = GLES20.glGetAttribLocation(mExternalProgram, "aTexCoord");
        mTextureMatrixHandle = GLES20.glGetUniformLocation(mExternalProgram, "uTextureMatrix");
        mCropHandle = GLES20.glGetUniformLocation(mExternalProgram, "uCrop");
        mFilterColorHandle = GLES20.glGetUniformLocation(mExternalProgram, "uFilterColor");
        mFilterOnHandle = GLES20.glGetUniformLocation(mExternalProgram, "uFilterOn");
        mFilterParamsHandle = GLES20.glGetUniformLocation(mExternalProgram, "uFilterParams");
        mFadeHandle = GLES20.glGetUniformLocation(mExternalProgram, "uFade");
        mRotationHandle = GLES20.glGetUniformLocation(mExternalProgram, "uRotation");

        mOverlayPositionHandle = GLES20.glGetAttribLocation(mOverlayProgram, "aPosition");
        mOverlayTexCoordHandle = GLES20.glGetAttribLocation(mOverlayProgram, "aTexCoord");
        mOverlayTextureHandle = GLES20.glGetUniformLocation(mOverlayProgram, "uTexture");
        mOverlayAlphaHandle = GLES20.glGetUniformLocation(mOverlayProgram, "uAlpha");
        mOverlayMatrixHandle = GLES20.glGetUniformLocation(mOverlayProgram, "uMatrix");
        GLES20.glUseProgram(mOverlayProgram);
        GLES20.glUniform1i(mOverlayTextureHandle, 0);
        GLES20.glUniformMatrix4fv(mOverlayMatrixHandle, 1, false, identity(), 0);

        mCompositePositionHandle = GLES20.glGetAttribLocation(mCompositeProgram, "aPosition");
        mCompositeTexCoordHandle = GLES20.glGetAttribLocation(mCompositeProgram, "aTexCoord");
        mCurrentTextureHandle = GLES20.glGetUniformLocation(mCompositeProgram, "uCurrent");
        mPreviousTextureHandle = GLES20.glGetUniformLocation(mCompositeProgram, "uPrevious");
        mProgressHandle = GLES20.glGetUniformLocation(mCompositeProgram, "uProgress");
        mTransitionTypeHandle = GLES20.glGetUniformLocation(mCompositeProgram, "uTransitionType");
        GLES20.glUseProgram(mCompositeProgram);
        GLES20.glUniform1i(mCurrentTextureHandle, 0);
        GLES20.glUniform1i(mPreviousTextureHandle, 1);

        float[] vertices = {-1, -1, 1, -1, -1, 1, 1, 1};
        mVertexBuffer = floatBuffer(vertices);
        float[] texCoords = {0, 0, 1, 0, 0, 1, 1, 1};
        mTexBuffer = floatBuffer(texCoords);
        mOverlayTexBuffer = floatBuffer(new float[]{0, 1, 1, 1, 0, 0, 1, 0});
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        // 保留纹理 id，overlay 与主画面共用 0 号纹理单元即可。
        if (titleTexture != 0) {
            mTitleTexture = titleTexture;
        }
        if (watermarkTexture != 0) {
            mWatermarkTexture = watermarkTexture;
        }
    }

    private int mTitleTexture;
    private int mWatermarkTexture;

    int getExternalTextureId() {
        return mExternalTexture;
    }

    void makeCurrent(EGLSurface surface) {
        if (!EGL14.eglMakeCurrent(mDisplay, mPBuffer, mPBuffer, mContext)) {
            throw new IllegalStateException("eglMakeCurrent 失败");
        }
        if (!EGL14.eglMakeCurrent(mDisplay, surface, surface, mContext)) {
            throw new IllegalStateException("eglMakeCurrent(window) 失败");
        }
    }

    void draw(float[] textureMatrix, int sourceWidth, int sourceHeight, int rotation,
              boolean filterOn, int filterColor, float[] filterParams,
              float transitionProgress, int transitionType,
              boolean showTitle, float titleAlpha, boolean showWatermark, long timestampNs) {
        // 先画当前解码帧到离屏纹理，避免下一镜头覆盖上一镜头的最后一帧。
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, mFrameFbo);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D, mCurrentFrameTexture, 0);
        GLES20.glViewport(0, 0, mWidth, mHeight);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glUseProgram(mExternalProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, mExternalTexture);
        GLES20.glUniformMatrix4fv(mTextureMatrixHandle, 1, false, textureMatrix, 0);
        boolean sideways = rotation == 90 || rotation == 270;
        float displayWidth = sideways ? sourceHeight : sourceWidth;
        float displayHeight = sideways ? sourceWidth : sourceHeight;
        float outputAspect = (float) mWidth / mHeight;
        float sourceAspect = displayWidth / Math.max(1, displayHeight);
        float cropX = sourceAspect > outputAspect ? sourceAspect / outputAspect : 1f;
        float cropY = sourceAspect < outputAspect ? outputAspect / sourceAspect : 1f;
        GLES20.glUniform2f(mCropHandle, cropX, cropY);
        GLES20.glUniform1f(mRotationHandle, (float) Math.toRadians(rotation));
        GLES20.glUniform4f(mFilterColorHandle,
                ((filterColor >> 16) & 0xff) / 255f,
                ((filterColor >> 8) & 0xff) / 255f,
                (filterColor & 0xff) / 255f,
                ((filterColor >>> 24) & 0xff) / 255f);
        GLES20.glUniform1f(mFilterOnHandle, filterOn ? 1f : 0f);
        float[] params = filterParams != null && filterParams.length >= 4
                ? filterParams : new float[]{1f, 1f, 0f, 0f};
        GLES20.glUniform4f(mFilterParamsHandle, params[0], params[1], params[2], params[3]);
        GLES20.glUniform1f(mFadeHandle, 1f);
        bindAttribute(mPositionHandle, mVertexBuffer, 2);
        bindAttribute(mTexCoordHandle, mTexBuffer, 2);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        // 当前帧与上一帧做 smoothstep 交叉溶解，progress=1 时完全显示当前帧。
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glViewport(0, 0, mWidth, mHeight);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GLES20.glUseProgram(mCompositeProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mCurrentFrameTexture);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mPreviousFrameTexture);
        GLES20.glUniform1f(mProgressHandle, Math.max(0f, Math.min(1f, transitionProgress)));
        GLES20.glUniform1i(mTransitionTypeHandle, transitionType);
        bindAttribute(mCompositePositionHandle, mVertexBuffer, 2);
        bindAttribute(mCompositeTexCoordHandle, mTexBuffer, 2);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);

        if (showTitle && mTitleTexture != 0) {
            drawOverlay(mTitleTexture, -0.78f, -0.16f, 1.56f, 0.32f, titleAlpha);
        }
        if (showWatermark && mWatermarkTexture != 0) {
            drawOverlay(mWatermarkTexture, 0.48f, -0.88f, 0.45f, 0.11f, 0.65f);
        }
        int oldCurrent = mCurrentFrameTexture;
        mCurrentFrameTexture = mPreviousFrameTexture;
        mPreviousFrameTexture = oldCurrent;
        EGLExt.eglPresentationTimeANDROID(mDisplay, mWindow, timestampNs);
        if (!EGL14.eglSwapBuffers(mDisplay, mWindow)) {
            throw new IllegalStateException("eglSwapBuffers 失败");
        }
    }

    private int mWidth;
    private int mHeight;

    void setSize(int width, int height) {
        mWidth = width;
        mHeight = height;
    }

    private void drawOverlay(int texture, float x, float y, float width, float height, float alpha) {
        GLES20.glUseProgram(mOverlayProgram);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glUniform1f(mOverlayAlphaHandle, alpha);
        float[] vertices = {
                x, y, x + width, y, x, y + height, x + width, y + height
        };
        FloatBuffer vertexBuffer = floatBuffer(vertices);
        bindAttribute(mOverlayPositionHandle, vertexBuffer, 2);
        bindAttribute(mOverlayTexCoordHandle, mOverlayTexBuffer, 2);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    void release() {
        if (mDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(mDisplay, mPBuffer, mPBuffer, mContext);
            if (mExternalProgram != 0) GLES20.glDeleteProgram(mExternalProgram);
            if (mCompositeProgram != 0) GLES20.glDeleteProgram(mCompositeProgram);
            if (mOverlayProgram != 0) GLES20.glDeleteProgram(mOverlayProgram);
            if (mFrameFbo != 0) GLES20.glDeleteFramebuffers(1, new int[]{mFrameFbo}, 0);
            if (mExternalTexture != 0) {
                int[] textures = {mExternalTexture, mTitleTexture, mWatermarkTexture,
                        mCurrentFrameTexture, mPreviousFrameTexture};
                GLES20.glDeleteTextures(textures.length, textures, 0);
            }
            EGL14.eglMakeCurrent(mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (mWindow != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(mDisplay, mWindow);
            if (mPBuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(mDisplay, mPBuffer);
            if (mContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(mDisplay, mContext);
            EGL14.eglTerminate(mDisplay);
        }
        mDisplay = EGL14.EGL_NO_DISPLAY;
        mContext = EGL14.EGL_NO_CONTEXT;
        mWindow = EGL14.EGL_NO_SURFACE;
        mPBuffer = EGL14.EGL_NO_SURFACE;
    }

    private static void bindAttribute(int handle, FloatBuffer buffer, int size) {
        buffer.position(0);
        GLES20.glEnableVertexAttribArray(handle);
        GLES20.glVertexAttribPointer(handle, size, GLES20.GL_FLOAT, false, 0, buffer);
    }

    private static FloatBuffer floatBuffer(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(values.length * FLOAT_SIZE);
        buffer.order(ByteOrder.nativeOrder());
        FloatBuffer result = buffer.asFloatBuffer();
        result.put(values);
        result.position(0);
        return result;
    }

    private static float[] identity() {
        return new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    }

    private static int createExternalTexture() {
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0]);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return textures[0];
    }

    private static int createFrameTexture(int width, int height) {
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        return textures[0];
    }

    private static int createTexture(Bitmap bitmap) {
        if (bitmap == null) return 0;
        int[] textures = new int[1];
        GLES20.glGenTextures(1, textures, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        return textures[0];
    }

    private static int buildProgram(String vertexSource, String fragmentSource) {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (status[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException("GL program 链接失败: " + log);
        }
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("GL shader 编译失败: " + log);
        }
        return shader;
    }

    private static final String VERTEX_SHADER = "attribute vec2 aPosition;\n"
            + "attribute vec2 aTexCoord;\n"
            + "uniform mat4 uTextureMatrix;\n"
            + "uniform vec2 uCrop;\n"
            + "uniform float uRotation;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ float c=cos(uRotation); float s=sin(uRotation); "
            + "vec2 p=mat2(c,s,-s,c)*aPosition; gl_Position=vec4(p,0.0,1.0); "
            + "vec2 coord=(aTexCoord-0.5)/uCrop+0.5; "
            + "vTexCoord=(uTextureMatrix*vec4(coord,0.0,1.0)).xy; }";

    private static final String EXTERNAL_FRAGMENT_SHADER = "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float;\n"
            + "uniform samplerExternalOES uTexture;\n"
            + "uniform vec4 uFilterColor;\n"
            + "uniform float uFilterOn;\n"
            + "uniform vec4 uFilterParams;\n" // x=饱和度 y=对比度 z=色温 w=褪色
            + "uniform float uFade;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ vec4 src=texture2D(uTexture,vTexCoord); "
            + "vec3 color=src.rgb; "
            // 色温：正值加暖(R+)冷(B-)，负值相反
            + "color.r+=uFilterParams.z*0.06*uFilterOn; "
            + "color.b-=uFilterParams.z*0.06*uFilterOn; "
            // 饱和度：向灰度插值
            + "float l=dot(color,vec3(0.299,0.587,0.114)); "
            + "color=mix(vec3(l),color,clamp(uFilterParams.x,0.0,2.0)*uFilterOn+(1.0-uFilterOn)); "
            // 对比度
            + "color=(color-0.5)*mix(1.0,clamp(uFilterParams.y,0.0,2.0),uFilterOn)+0.5; "
            // 褪色/雾化：暗部 lift
            + "color=mix(color,color*0.82+0.18,uFilterParams.w*uFilterOn); "
            // 叠加色调
            + "color=mix(color,uFilterColor.rgb,uFilterColor.a*0.22*uFilterOn); "
            + "gl_FragColor=vec4(clamp(color,0.0,1.0)*uFade,1.0); }";

    private static final String COMPOSITE_VERTEX_SHADER = "attribute vec2 aPosition;\n"
            + "attribute vec2 aTexCoord;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ gl_Position=vec4(aPosition,0.0,1.0); vTexCoord=aTexCoord; }";

    private static final String COMPOSITE_FRAGMENT_SHADER = "precision mediump float;\n"
            + "uniform sampler2D uCurrent;\n"
            + "uniform sampler2D uPrevious;\n"
            + "uniform float uProgress;\n"
            + "uniform int uTransitionType;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ "
            + "float t=clamp(uProgress,0.0,1.0); "
            + "float te=smoothstep(0.0,1.0,t); "
            + "vec2 uv=vTexCoord; "
            + "vec3 result; "
            + "if(uTransitionType==1){ " // 淡入黑
            + "result=mix(texture2D(uPrevious,uv).rgb*(1.0-te),texture2D(uCurrent,uv).rgb*t,1.0); "
            + "} else if(uTransitionType==2){ " // 左推入：当前帧从右向左推
            + "vec2 puv=vec2(uv.x+t,uv.y); vec2 cuv=vec2(uv.x-1.0+t,uv.y); "
            + "result=texture2D(uPrevious,clamp(puv,0.0,1.0)).rgb; "
            + "if(cuv.x>=0.0) result=texture2D(uCurrent,cuv).rgb; "
            + "} else if(uTransitionType==3){ " // 上推入
            + "vec2 puv=vec2(uv.x,uv.y+t); vec2 cuv=vec2(uv.x,uv.y-1.0+t); "
            + "result=texture2D(uPrevious,clamp(puv,0.0,1.0)).rgb; "
            + "if(cuv.y>=0.0) result=texture2D(uCurrent,cuv).rgb; "
            + "} else if(uTransitionType==4){ " // 推近：当前帧从中心放大
            + "float s=mix(1.4,1.0,te); vec2 cuv=(uv-0.5)/s+0.5; "
            + "result=mix(texture2D(uPrevious,uv).rgb,texture2D(uCurrent,clamp(cuv,0.0,1.0)).rgb,te); "
            + "} else if(uTransitionType==5){ " // 拉远：上一帧从中心放大淡出
            + "float s=mix(1.0,1.4,te); vec2 puv=(uv-0.5)/s+0.5; "
            + "result=mix(texture2D(uPrevious,clamp(puv,0.0,1.0)).rgb,texture2D(uCurrent,uv).rgb,te); "
            + "} else if(uTransitionType==6){ " // 闪白
            + "vec3 c=mix(texture2D(uPrevious,uv).rgb,texture2D(uCurrent,uv).rgb,te); "
            + "c=mix(c,vec3(1.0),sin(t*3.14159265)*0.85); result=c; "
            + "} else if(uTransitionType==7){ " // 灰度淡入
            + "vec3 c=mix(texture2D(uPrevious,uv).rgb,texture2D(uCurrent,uv).rgb,te); "
            + "float g=dot(c,vec3(0.299,0.587,0.114)); result=mix(vec3(g),c,te); "
            + "} else { " // 0 溶解
            + "result=mix(texture2D(uPrevious,uv).rgb,texture2D(uCurrent,uv).rgb,te); "
            + "} "
            + "gl_FragColor=vec4(result,1.0); }";

    private static final String OVERLAY_VERTEX_SHADER = "attribute vec2 aPosition;\n"
            + "attribute vec2 aTexCoord;\n"
            + "uniform mat4 uMatrix;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ gl_Position=uMatrix*vec4(aPosition,0.0,1.0); vTexCoord=aTexCoord; }";

    private static final String OVERLAY_FRAGMENT_SHADER = "precision mediump float;\n"
            + "uniform sampler2D uTexture;\n"
            + "uniform float uAlpha;\n"
            + "varying vec2 vTexCoord;\n"
            + "void main(){ vec4 c=texture2D(uTexture,vTexCoord); gl_FragColor=vec4(c.rgb,c.a*uAlpha); }";
}
