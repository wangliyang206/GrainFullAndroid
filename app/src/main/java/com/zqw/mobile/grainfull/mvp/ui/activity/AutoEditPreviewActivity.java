package com.zqw.mobile.grainfull.mvp.ui.activity;

import static com.jess.arms.utils.Preconditions.checkNotNull;

import android.content.ContentValues;
import android.content.Intent;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.database.Cursor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.jess.arms.base.BaseActivity;
import com.jess.arms.base.DefaultAdapter;
import com.jess.arms.di.component.AppComponent;
import com.jess.arms.utils.ArmsUtils;
import com.umeng.analytics.MobclickAgent;
import com.zqw.mobile.grainfull.R;
import com.zqw.mobile.grainfull.app.utils.CommonUtils;
import com.zqw.mobile.grainfull.di.component.DaggerAutoEditPreviewComponent;
import com.zqw.mobile.grainfull.mvp.contract.AutoEditPreviewContract;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditEngine;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditFilter;
import com.zqw.mobile.grainfull.mvp.model.autoedit.AutoEditTransition;
import com.zqw.mobile.grainfull.mvp.model.autoedit.MusicLibrary;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditProject;
import com.zqw.mobile.grainfull.mvp.model.entity.AutoEditStyle;
import com.zqw.mobile.grainfull.mvp.model.entity.EditSegment;
import com.zqw.mobile.grainfull.mvp.model.entity.VideoClip;
import com.zqw.mobile.grainfull.mvp.presenter.AutoEditPreviewPresenter;
import com.zqw.mobile.grainfull.mvp.ui.adapter.AutoEditTimelineAdapter;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import butterknife.BindView;
import butterknife.OnClick;

/**
 * ================================================
 * Description:影片自动编辑 - 预览与微调(对应 DJI AutoEditActivity)
 * ================================================
 */
public class AutoEditPreviewActivity extends BaseActivity<AutoEditPreviewPresenter>
        implements AutoEditPreviewContract.View, SurfaceHolder.Callback,
        DefaultAdapter.OnRecyclerViewItemClickListener {

    public static final String EXTRA_URIS = "URIS";
    public static final String EXTRA_STYLE = "STYLE";
    public static final String EXTRA_SEED = "SEED";

    /*------------------------------------------控件信息------------------------------------------*/
    @BindView(R.id.surface_autoeditpreview)
    SurfaceView mSurfaceView;
    @BindView(R.id.surface_autoeditpreview_next)
    SurfaceView mNextSurfaceView;
    @BindView(R.id.view_autoeditpreview_filter)
    View mViewFilter;
    @BindView(R.id.view_autoeditpreview_flash)
    View mViewFlash;
    @BindView(R.id.txvi_autoeditpreview_opening)
    TextView mTxviOpening;
    @BindView(R.id.imvi_autoeditpreview_play)
    View mImviPlay;
    @BindView(R.id.txvi_autoeditpreview_time)
    TextView mTxviTime;
    @BindView(R.id.btn_autoeditpreview_opening)
    TextView mBtnOpening;
    @BindView(R.id.btn_autoeditpreview_filter)
    TextView mBtnFilter;
    @BindView(R.id.btn_autoeditpreview_hd)
    TextView mBtnHd;
    @BindView(R.id.btn_autoeditpreview_transition)
    TextView mBtnTransition;
    @BindView(R.id.txvi_autoeditpreview_music)
    TextView mTxviMusic;
    @BindView(R.id.btn_autoeditpreview_music)
    View mBtnMusic;
    @BindView(R.id.recycler_autoeditpreview_timeline)
    RecyclerView mRecyclerTimeline;
    @BindView(R.id.btn_autoeditpreview_voice)
    TextView mBtnVoice;
    @BindView(R.id.btn_autoeditpreview_regenerate)
    View mBtnRegenerate;
    @BindView(R.id.btn_autoeditpreview_delete)
    TextView mBtnDelete;
    @BindView(R.id.lila_autoeditpreview_loading)
    View mLilaLoading;
    @BindView(R.id.txvi_autoeditpreview_loading)
    TextView mTxviLoading;
    @BindView(R.id.lila_autoeditpreview_export)
    View mLilaExport;
    @BindView(R.id.progress_autoeditpreview_export)
    ProgressBar mProgressExport;
    @BindView(R.id.txvi_autoeditpreview_export)
    TextView mTxviExport;
    @BindView(R.id.btn_autoeditpreview_cancel_export)
    View mBtnCancelExport;

    /*------------------------------------------业务信息------------------------------------------*/
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final List<VideoClip> mClips = new ArrayList<>();

    private AutoEditProject mProject;
    private AutoEditStyle mStyle = AutoEditStyle.RECOMMEND;
    private long mSeed;
    private AutoEditTimelineAdapter mTimelineAdapter;

    private boolean mSurfaceReady;
    private SurfaceView mActiveSurfaceView;
    private SurfaceView mIncomingSurfaceView;
    private MediaPlayer mVideoPlayer;
    private MediaPlayer mIncomingPlayer;
    private boolean mIncomingPrepared;
    private boolean mTransitioning;
    private int mPendingNextIndex = -1;
    private Runnable mFadeRunnable;
    private float mFadeProgress;
    private MediaPlayer mMusicPlayer;
    private boolean mMusicPrepared;
    private boolean mSegmentPrepared;
    private boolean mPlaying;
    private int mCurrentIndex;
    private long mPlayedBeforeMs;
    private int mSelectedSegment;

    /**
     * 预加载（pre-roll）：当前镜头播放时就提前把下一镜头 prepare + seek 到位，
     * 把这段耗时从转场窗口挪出去，避免切镜瞬间的黑帧/停顿。
     * - mPrefetchedIndex      已预加载的镜头下标，-1 表示无
     * - mIncomingSeekDone     incoming 是否已 seek 到 inMs（MediaPlayer 的 seek 是异步的）
     * - mCrossFadeArmed       转场触发点已到，等 incoming seek 完成即开播淡入
     */
    private int mPrefetchedIndex = -1;
    private boolean mIncomingSeekDone;
    private boolean mCrossFadeArmed;

    /**
     * 预热代数：每次预加载/释放 incoming 时自增，用于作废上一批的"首帧预热"延迟任务，
     * 防止旧的延迟回调把正在淡入的播放器误暂停。
     */
    private int mPrimeGeneration;
    /** 时间文本上次显示的整秒，避免每 40ms 无谓地刷新 TextView。 */
    private long mLastShownSecond = -1;
    /** 音量缓存：MediaPlayer.setVolume 是 Binder 跨进程调用，转场每 16ms 触发，
     *  变化很小时跳过，避免一帧内 3 次跨进程调用造成低端机顿挫。 */
    private float mLastMainVol = -1f;
    private float mLastIncomingVol = -1f;
    private float mLastMusicVol = -1f;

    /** 转场轮询间隔：40ms 足够精确，又不像 16ms 那样在主线程频繁抖动。 */
    private static final long TICK_INTERVAL_MS = 40L;
    /** 转场最长不超过镜头的 40%，防止短镜头被叠化“吃掉”导致画面粘滞。 */
    private static final float MAX_TRANSITION_RATIO = 0.4f;
    /** 预加载最多提前多少毫秒（给 prepare/seek 留余量）。短镜头会按自身时长进一步收窄，见 adaptivePreloadLeadMs。 */
    private static final long PRELOAD_LEAD_MS = 900L;
    /**
     * 预加载/首帧预热要避开当前镜头刚起播的解码高峰：至少等镜头开播这么久再触发。
     * 项目镜头只有 1.2~3.3 秒，固定 900ms 提前量会让预热撞在镜头开头，
     * 两个播放器同时解码首帧，表现为"每个片段一开头就顿一下"。
     */
    private static final long PRELOAD_SETTLE_MS = 250L;

    private Runnable mTicker;
    private Runnable mOpeningHider;
    private boolean mExporting;
    private boolean mMusicChanging;
    private String mMusicDisplayName = "";

    @Override
    public void setupActivityComponent(@NonNull AppComponent appComponent) {
        DaggerAutoEditPreviewComponent
                .builder()
                .appComponent(appComponent)
                .view(this)
                .build()
                .inject(this);
    }

    @Override
    public int initView(@Nullable Bundle savedInstanceState) {
        return R.layout.activity_auto_edit_preview;
    }

    /**
     * 预览页是深色主题（顶栏 #FF111111），状态栏需透明并配白色图标；
     * 基类默认 useStatusBarColor() 返回白色，会把状态栏刷成白底，与深色顶栏割裂。
     * 这里按项目深色页面惯例返回 -1（纯透明），图标用浅色。
     */
    @Override
    public int useStatusBarColor() {
        return -1;
    }

    @Override
    public boolean useLightStatusBar() {
        return false;
    }

    @Override
    public void initData(@Nullable Bundle savedInstanceState) {
        // 状态栏透明后内容会延伸到状态栏底部，顶栏需手动下移一个状态栏高度，
        // 否则"返回 / 标题 / 完成"按钮会与状态栏重叠、无法点击。
        fitTopBarBelowStatusBar();

        // 友盟统计 - 自定义事件
        MobclickAgent.onEvent(getApplicationContext(), "auto_edit_preview");

        Intent intent = getIntent();
        ArrayList<String> uris = intent.getStringArrayListExtra(EXTRA_URIS);
        mSeed = intent.getLongExtra(EXTRA_SEED, System.currentTimeMillis());
        try {
            mStyle = AutoEditStyle.valueOf(intent.getStringExtra(EXTRA_STYLE));
        } catch (Exception ignored) {
        }

        mTimelineAdapter = new AutoEditTimelineAdapter(new ArrayList<>());
        mTimelineAdapter.setOnItemClickListener(this);
        mTimelineAdapter.setOnItemLongClickListener(this::editSegment);
        mRecyclerTimeline.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        mRecyclerTimeline.setAdapter(mTimelineAdapter);

        mActiveSurfaceView = mSurfaceView;
        mIncomingSurfaceView = mNextSurfaceView;
        mSurfaceView.getHolder().addCallback(this);
        mNextSurfaceView.getHolder().addCallback(this);

        if (uris == null || uris.isEmpty()) {
            AutoEditProject restored = mPresenter.loadProject();
            if (restored != null && !restored.segments.isEmpty()) {
                mStyle = restored.style;
                mSeed = restored.seed;
                for (EditSegment segment : restored.segments) mClips.add(segment.clip);
                onProjectBuilt(restored, 0, false);
                showMessage("已恢复上次未完成的影片");
                return;
            }
            showMessage("没有可编辑的素材");
            finish();
            return;
        }

        analyzeClips(uris);
    }

    /**
     * 状态栏设为透明后，布局会从屏幕顶部（y=0）开始绘制，顶栏按钮被状态栏盖住。
     * 这里把顶栏整体下移一个状态栏高度，并把顶栏高度同步增加，保证按钮可点、
     * 视频区及下方控件不被挤压重叠。用 px 计算，兼容不同密度与刘海屏机型。
     */
    private void fitTopBarBelowStatusBar() {
        View topBar = findViewById(R.id.lila_autoeditpreview_top);
        if (topBar == null) return;
        int statusBarHeight = CommonUtils.getHeight(this);
        if (statusBarHeight <= 0) return;
        ViewGroup.LayoutParams lp = topBar.getLayoutParams();
        // 原顶栏固定 50dp，增加状态栏高度作为顶部 padding
        int baseHeight = Math.round(50 * getResources().getDisplayMetrics().density);
        lp.height = statusBarHeight + baseHeight;
        topBar.setLayoutParams(lp);
        topBar.setPadding(0, statusBarHeight, 0, 0);
    }

    /** 后台"识别精华片段" */
    private void analyzeClips(List<String> uris) {
        mLilaLoading.setVisibility(View.VISIBLE);
        mTxviLoading.setText("正在识别片段中的精华部分…");
        mPresenter.analyzeClips(uris);
    }

    @Override
    public void onClipsAnalyzed(List<VideoClip> clips) {
        mLilaLoading.setVisibility(View.GONE);
        mClips.clear();
        if (clips != null) {
            mClips.addAll(clips);
        }
        buildProject(false);
    }

    private void buildProject(boolean regenerate) {
        if (mClips.isEmpty()) {
            showMessage("素材解析失败");
            finish();
            return;
        }
        mPresenter.buildProject(mClips, mStyle, mSeed, regenerate);
    }

    @Override
    public void onProjectBuilt(AutoEditProject project, int excluded, boolean regenerate) {
        if (project == null || project.segments.isEmpty()) {
            showMessage("所选素材时长不足，无法生成影片");
            finish();
            return;
        }
        if (mMusicChanging && mProject != null) {
            project.originalVoice = mProject.originalVoice;
            project.filterOn = mProject.filterOn;
            project.openingOn = mProject.openingOn;
            project.transitionOn = mProject.transitionOn;
            project.watermarkOn = mProject.watermarkOn;
            project.openingText = mProject.openingText;
        }
        mProject = project;
        mMusicChanging = false;
        mLilaLoading.setVisibility(View.GONE);
        if (excluded > 0) {
            showMessage("已跳过 " + excluded + " 个无效或超出数量/时长限制的片段");
        }

        mSelectedSegment = 0;
        mTimelineAdapter.setData(project.segments);
        mTimelineAdapter.setSelectedIndex(0);
        mTxviMusic.setText(mMusicDisplayName.isEmpty() ? project.musicName() : mMusicDisplayName);
        mTxviOpening.setText(project.openingText);
        updateToggleViews();
        applyFilter();
        mLastShownSecond = -1; // 工程重建后强制刷新时间文本（总时长可能已变化）
        updateTimeText(0);
        mPresenter.saveProject(project);
        setupMusic();

        if (regenerate) {
            showMessage("已重新生成：" + project.schemeName);
        }
        if (mSurfaceReady) {
            startPlayback();
        }
    }

    private void updateToggleViews() {
        if (mProject == null) {
            return;
        }
        mBtnOpening.setText(mProject.openingOn ? "片头 开" : "片头 关");
        mBtnOpening.setTextColor(mProject.openingOn ? 0xFF1C8CEF : 0xFF9B9B9B);
        AutoEditFilter filter = AutoEditFilter.get(mProject.filterStyle);
        AutoEditTransition transition = AutoEditTransition.get(mProject.transitionType);
        mBtnFilter.setText(mProject.filterOn ? "滤镜·" + filter.name : "滤镜 关");
        mBtnFilter.setTextColor(mProject.filterOn ? 0xFF1C8CEF : 0xFF9B9B9B);
        mBtnTransition.setText(mProject.transitionOn ? "转场·" + transition.name : "转场 关");
        mBtnTransition.setTextColor(mProject.transitionOn ? 0xFF1C8CEF : 0xFF9B9B9B);
        mBtnVoice.setText(mProject.originalVoice ? "原声 开" : "原声 关");
        mBtnVoice.setTextColor(mProject.originalVoice ? 0xFF1C8CEF : 0xFF9B9B9B);
        mBtnDelete.setTextColor(0xFF9B9B9B);
    }

    private void applyFilter() {
        int color = 0x00000000;
        if (mProject != null && mProject.filterOn) {
            // 预览层用调色预设的叠加色近似（MediaPlayer+SurfaceView 无法逐像素 LUT）；
            // 完整的参数化调色在导出层 GLES shader 中执行。
            color = AutoEditFilter.get(mProject.filterStyle).tint;
        }
        mViewFilter.setBackgroundColor(color);
    }

    /*------------------------------------------播放------------------------------------------*/

    private void startPlayback() {
        if (mProject == null) {
            return;
        }
        releaseVideo();
        mCurrentIndex = 0;
        mPlayedBeforeMs = 0;
        mLastShownSecond = -1;
        mPlaying = true;
        mImviPlay.setVisibility(View.GONE);
        playSegment(0);
        startMusic();
        showOpeningIfNeeded();
    }

    private void showOpeningIfNeeded() {
        if (mProject == null || !mProject.openingOn) {
            mTxviOpening.setVisibility(View.GONE);
            return;
        }
        mTxviOpening.setVisibility(View.VISIBLE);
        if (mOpeningHider != null) {
            mHandler.removeCallbacks(mOpeningHider);
        }
        mOpeningHider = () -> mTxviOpening.setVisibility(View.GONE);
        mHandler.postDelayed(mOpeningHider, mProject.openingMs);
    }

    private void playSegment(int index) {
        releaseVideo();
        if (mProject == null || index >= mProject.segments.size()) {
            onPlaybackFinished();
            return;
        }
        mCurrentIndex = index;
        mSelectedSegment = index;
        mTimelineAdapter.setSelectedIndex(index);
        mRecyclerTimeline.scrollToPosition(index);

        EditSegment segment = mProject.segments.get(index);
        mSegmentPrepared = false;
        mVideoPlayer = createSegmentPlayer(segment, mActiveSurfaceView);
        try {
            mVideoPlayer.setDataSource(this, segment.clip.getUri());
            mVideoPlayer.prepareAsync();
        } catch (Exception e) {
            nextSegment();
        }
    }

    /**
     * 播放器事件监听全部按"回调发生时"的角色动态判断，而不是靠创建时的 incoming 布尔。
     * 预加载的 incoming 在转场结束后会转正为 mVideoPlayer；若继续用创建时的角色判断，
     * 它转正后的 completion / error / seek 回调会全部失效，导致切镜后偶发卡住、卡顿。
     */
    private MediaPlayer createSegmentPlayer(EditSegment segment, SurfaceView view) {
        MediaPlayer player = new MediaPlayer();
        Surface surface = view.getHolder().getSurface();
        if (surface != null && surface.isValid()) {
            player.setSurface(surface);
        }
        player.setOnPreparedListener(mp -> {
            if (mp != mIncomingPlayer && mp != mVideoPlayer) return;
            try {
                // seek 完成前画面可能停在上一帧甚至黑屏；必须等 seek 真正到位再处理。
                mp.setOnSeekCompleteListener(seekMp -> onSeekDone(seekMp));
                mp.seekTo((int) segment.inMs);
            } catch (Exception e) {
                // seek 注册失败时退化为直接处理，保证仍可播放。
                onSeekDone(mp);
            }
        });
        player.setOnCompletionListener(mp -> {
            if (mp != mVideoPlayer || !mPlaying || mTransitioning) return;
            nextSegment();
        });
        player.setOnErrorListener((mp, what, extra) -> {
            if (mp == mIncomingPlayer) {
                cancelTransition();
                playSegment(mPendingNextIndex >= 0 ? mPendingNextIndex : mCurrentIndex + 1);
            } else if (mp == mVideoPlayer && mPlaying && !mTransitioning) {
                nextSegment();
            }
            return true;
        });
        return player;
    }

    /** seek 到位后按播放器"当前角色"推进：主播放器开播 / 预加载播放器待命。 */
    private void onSeekDone(MediaPlayer mp) {
        if (mp == mIncomingPlayer) {
            mIncomingPrepared = true;
            mIncomingSeekDone = true;
            // 预热首帧：把画面真正解码到 Surface，避免淡入瞬间黑闪。
            primeIncomingFrame(mp);
            if (mCrossFadeArmed) beginCrossFadeNow();
        } else if (mp == mVideoPlayer) {
            mSegmentPrepared = true;
            updateVolume();
            if (mPlaying) mp.start();
            startTicker();
            // 预加载改由 ticker 在接近镜头结尾时触发：
            // 过早 prepare/seek 会让两个解码器长时间并发，低端机/4K 素材必掉帧。
        }
    }

    /**
     * 首帧预热：仅 prepare + seek 的播放器在部分机型上 Surface 仍是黑的，直接淡入会黑闪。
     * 这里短暂起播再暂停，强制解码器把首帧绘制出来；用代数标记作废过期回调，
     * 避免延迟任务把已经开始淡入的播放器误暂停。
     */
    private void primeIncomingFrame(MediaPlayer mp) {
        final int generation = ++mPrimeGeneration;
        try {
            mp.setVolume(0f, 0f);
            mp.start();
        } catch (Exception ignored) {
            return;
        }
        mHandler.postDelayed(() -> {
            if (generation != mPrimeGeneration || mp != mIncomingPlayer) return;
            if (mTransitioning || mCrossFadeArmed || !mPlaying) return; // 转场已接管，别打断
            pausePlayer(mp);
        }, 90L);
    }

    /**
     * 预加载下一镜头：提前 prepare + seek 到入点，停在首帧待命。
     * 这样真正切镜时只需 start + alpha 淡入，不再有 seek 黑帧。
     */
    private void preloadNextSegment() {
        if (mProject == null || mCurrentIndex + 1 >= mProject.segments.size()) {
            return;
        }
        int next = mCurrentIndex + 1;
        if (mPrefetchedIndex == next && mIncomingPlayer != null) {
            return; // 已经预加载过
        }
        releaseIncomingPlayer();
        mPrefetchedIndex = next;
        mPendingNextIndex = next;
        mIncomingPrepared = false;
        mIncomingSeekDone = false;
        mIncomingSurfaceView.setAlpha(0f);
        EditSegment segment = mProject.segments.get(next);
        mIncomingPlayer = createSegmentPlayer(segment, mIncomingSurfaceView);
        try {
            mIncomingPlayer.setDataSource(this, segment.clip.getUri());
            mIncomingPlayer.prepareAsync();
        } catch (Exception e) {
            releaseIncomingPlayer();
        }
    }

    private void startCrossFade(int nextIndex) {
        if (mTransitioning || mProject == null || nextIndex >= mProject.segments.size()) {
            return;
        }
        mTransitioning = true;
        mPendingNextIndex = nextIndex;
        mFadeProgress = 0f;
        mCrossFadeArmed = false;
        mIncomingSurfaceView.setAlpha(0f);

        // 优先复用预加载好的播放器：它已经 seek 到入点，开播即出画面，无黑帧。
        if (mPrefetchedIndex == nextIndex && mIncomingPlayer != null && mIncomingSeekDone) {
            beginCrossFadeNow();
            return;
        }
        // 预加载未就绪（慢速存储 / 刚跳转）：标记待办，等 seek 完成回调里开播淡入，
        // 避免像旧逻辑那样在转场窗口里 create + prepare + seek 造成卡顿。
        mCrossFadeArmed = true;
        if (mIncomingPlayer == null || mPrefetchedIndex != nextIndex) {
            releaseIncomingPlayer();
            mPrefetchedIndex = nextIndex;
            EditSegment next = mProject.segments.get(nextIndex);
            mIncomingPlayer = createSegmentPlayer(next, mIncomingSurfaceView);
            try {
                mIncomingPlayer.setDataSource(this, next.clip.getUri());
                mIncomingPlayer.prepareAsync();
            } catch (Exception e) {
                cancelTransition();
                playSegment(nextIndex);
            }
        }
    }

    /** incoming 已 seek 到位，真正开始交叉溶解：开播 + 启动 alpha 动画。 */
    private void beginCrossFadeNow() {
        if (mIncomingPlayer == null || mPendingNextIndex < 0) {
            return;
        }
        // 暂停中到达 seek 完成：保持在首帧待命，等恢复播放时再开播淡入，
        // 避免暂停期间动画跑完导致画面定格在错误状态。
        if (!mPlaying) {
            mCrossFadeArmed = true;
            return;
        }
        mCrossFadeArmed = false;
        try {
            mIncomingPlayer.start();
        } catch (Exception ignored) {
        }
        updateVolume();
        startFade();
    }

    /**
     * 按转场预设在预览层呈现可感知的差异效果。
     * 预览是 MediaPlayer + SurfaceView，无法逐帧复现导出层的 GLES shader，
     * 这里用 View 级 alpha/平移/缩放 + 闪光遮罩近似 8 种转场，让用户在选择后肉眼可见；
     * 完整转场仍在导出成片中由 VideoRenderer 呈现。
     */
    private void startFade() {
        if (mFadeRunnable != null) {
            mHandler.removeCallbacks(mFadeRunnable);
        }
        long duration = Math.max(120L, effectiveTransitionMs());
        final int type = AutoEditTransition.get(mProject.transitionType).shaderType;
        final SurfaceView active = mActiveSurfaceView;
        final SurfaceView incoming = mIncomingSurfaceView;
        final View flash = mViewFlash;
        final int width = Math.max(1, incoming.getWidth());
        final int height = Math.max(1, incoming.getHeight());
        // 每帧开始前复位变换，避免上一镜头的残留偏移影响本次转场。
        active.setTranslationX(0f);
        active.setTranslationY(0f);
        active.setScaleX(1f);
        active.setScaleY(1f);
        incoming.setTranslationX(0f);
        incoming.setTranslationY(0f);
        incoming.setScaleX(1f);
        incoming.setScaleY(1f);
        if (flash != null) flash.setAlpha(0f);

        long start = SystemClock.uptimeMillis();
        mFadeRunnable = new Runnable() {
            @Override
            public void run() {
                if (!mTransitioning || mIncomingPlayer == null) return;
                float t = Math.min(1f, (SystemClock.uptimeMillis() - start) / (float) duration);
                float s = t * t * (3f - 2f * t); // smoothstep
                mFadeProgress = s;

                switch (type) {
                    case 1: { // 淡入黑：先压暗到黑，再由黑渐显
                        float half = s < 0.5f ? s * 2f : (1f - s) * 2f;
                        if (flash != null) {
                            flash.setBackgroundColor(0xFF000000);
                            flash.setAlpha(half);
                        }
                        incoming.setAlpha(s);
                        break;
                    }
                    case 2: { // 左推入：incoming 从右侧滑入
                        incoming.setAlpha(1f);
                        incoming.setTranslationX((1f - s) * width);
                        active.setAlpha(1f - s * 0.35f);
                        break;
                    }
                    case 3: { // 上推入：incoming 从下方滑入
                        incoming.setAlpha(1f);
                        incoming.setTranslationY((1f - s) * height);
                        active.setAlpha(1f - s * 0.35f);
                        break;
                    }
                    case 4: { // 推近：incoming 从 0.82 放大到 1
                        incoming.setAlpha(s);
                        float scale = 0.82f + 0.18f * s;
                        incoming.setScaleX(scale);
                        incoming.setScaleY(scale);
                        break;
                    }
                    case 5: { // 拉远：incoming 从 1.18 缩小到 1
                        incoming.setAlpha(s);
                        float scale = 1.18f - 0.18f * s;
                        incoming.setScaleX(scale);
                        incoming.setScaleY(scale);
                        break;
                    }
                    case 6: { // 闪白：白色闪光先亮起再褪去
                        if (flash != null) {
                            flash.setBackgroundColor(0xFFFFFFFF);
                            flash.setAlpha(s < 0.5f ? s * 1.8f : (1f - s) * 1.8f);
                        }
                        incoming.setAlpha(s);
                        break;
                    }
                    case 7: { // 灰度淡入：暗化叠层渐隐，近似去色过渡
                        if (flash != null) {
                            flash.setBackgroundColor(0x88000000);
                            flash.setAlpha((1f - s) * 0.6f);
                        }
                        incoming.setAlpha(s);
                        break;
                    }
                    case 0: // 溶解
                    default:
                        incoming.setAlpha(s);
                        break;
                }
                updateVolume();
                if (t < 1f) {
                    mHandler.postDelayed(this, 16L);
                } else {
                    finishTransition();
                }
            }
        };
        mHandler.post(mFadeRunnable);
    }

    private void finishTransition() {
        if (!mTransitioning || mProject == null || mPendingNextIndex < 0) {
            return;
        }
        if (mFadeRunnable != null) {
            mHandler.removeCallbacks(mFadeRunnable);
            mFadeRunnable = null;
        }
        int nextIndex = mPendingNextIndex;
        MediaPlayer finished = mIncomingPlayer;
        boolean ready = mIncomingPrepared && finished != null;
        MediaPlayer old = mVideoPlayer;
        mVideoPlayer = ready ? finished : null;
        // incoming 转正为主播放器：它当前的音量就是 mLastIncomingVol，
        // 同步到主音量缓存，避免转正后首次 updateVolume 漏设或重复下发。
        if (ready) mLastMainVol = mLastIncomingVol;
        mLastIncomingVol = -1f;
        mIncomingPlayer = null;
        mSegmentPrepared = ready;
        mIncomingPrepared = false;
        mTransitioning = false;
        mPendingNextIndex = -1;
        mFadeProgress = 0f;
        if (old != null && old != finished) releasePlayer(old);

        SurfaceView previousActive = mActiveSurfaceView;
        mActiveSurfaceView = mIncomingSurfaceView;
        mIncomingSurfaceView = previousActive;
        mActiveSurfaceView.setAlpha(1f);
        mActiveSurfaceView.setTranslationX(0f);
        mActiveSurfaceView.setTranslationY(0f);
        mActiveSurfaceView.setScaleX(1f);
        mActiveSurfaceView.setScaleY(1f);
        mIncomingSurfaceView.setAlpha(0f);
        mIncomingSurfaceView.setTranslationX(0f);
        mIncomingSurfaceView.setTranslationY(0f);
        mIncomingSurfaceView.setScaleX(1f);
        mIncomingSurfaceView.setScaleY(1f);
        resetFlash();

        EditSegment oldSegment = mProject.segments.get(mCurrentIndex);
        mPlayedBeforeMs += oldSegment.durationMs();
        mCurrentIndex = nextIndex;
        mSelectedSegment = nextIndex;
        mTimelineAdapter.setSelectedIndex(nextIndex);
        mRecyclerTimeline.scrollToPosition(nextIndex);
        if (!ready) {
            playSegment(nextIndex);
            return;
        }
        // 关键：incoming 从 beginCrossFadeNow 起就一直在播放，这里绝不能再 pause→start，
        // 否则每次切镜都会产生一次可感知的停顿。直接接管播放并续上轮询即可。
        mPrefetchedIndex = -1;
        mIncomingSeekDone = false;
        mCrossFadeArmed = false;
        updateVolume();
        if (mPlaying) {
            startTicker();
        } else {
            pausePlayer(mVideoPlayer);
        }
    }

    /**
     * 预加载提前量按镜头时长自适应：
     * 目标是把 prepare + seek + 首帧预热落在镜头尾段，同时不早于"镜头开播 PRELOAD_SETTLE_MS 之后"，
     * 避免与当前镜头的首帧解码抢资源（短镜头上这一段重叠正是切镜顿挫的来源）。
     */
    private long adaptivePreloadLeadMs(long segmentMs, long leadMs) {
        long usable = segmentMs - leadMs - PRELOAD_SETTLE_MS;
        if (usable <= 0) {
            // 极短镜头：不再提前，转场触发时走就绪回调兜底，至少不制造开头双解码。
            return 0L;
        }
        return Math.min(PRELOAD_LEAD_MS, usable);
    }

    /** 转场时长按镜头长度钳制，短镜头不会被叠化吞掉。 */
    private long effectiveTransitionMs() {
        if (mProject == null || !mProject.transitionOn) {
            return 0L;
        }
        long configured = Math.max(0L, mProject.effectiveTransitionMs());
        EditSegment segment = (mProject.segments != null && mCurrentIndex < mProject.segments.size()
                && mCurrentIndex >= 0) ? mProject.segments.get(mCurrentIndex) : null;
        if (segment != null && segment.durationMs() > 0) {
            configured = Math.min(configured, (long) (segment.durationMs() * MAX_TRANSITION_RATIO));
        }
        return configured;
    }

    private void cancelTransition() {
        mTransitioning = false;
        mPendingNextIndex = -1;
        mIncomingPrepared = false;
        mIncomingSeekDone = false;
        mCrossFadeArmed = false;
        mPrefetchedIndex = -1;
        mFadeProgress = 0f;
        if (mFadeRunnable != null) {
            mHandler.removeCallbacks(mFadeRunnable);
            mFadeRunnable = null;
        }
        if (mActiveSurfaceView != null) {
            mActiveSurfaceView.setAlpha(1f);
            mActiveSurfaceView.setTranslationX(0f);
            mActiveSurfaceView.setTranslationY(0f);
            mActiveSurfaceView.setScaleX(1f);
            mActiveSurfaceView.setScaleY(1f);
        }
        if (mIncomingSurfaceView != null) {
            mIncomingSurfaceView.setAlpha(0f);
            mIncomingSurfaceView.setTranslationX(0f);
            mIncomingSurfaceView.setTranslationY(0f);
            mIncomingSurfaceView.setScaleX(1f);
            mIncomingSurfaceView.setScaleY(1f);
        }
        resetFlash();
        releaseIncomingPlayer();
    }

    /** 复位转场闪光层（淡入黑/闪白/灰度过渡共用）。 */
    private void resetFlash() {
        if (mViewFlash != null) mViewFlash.setAlpha(0f);
    }

    private void nextSegment() {
        if (mProject == null) {
            return;
        }
        EditSegment segment = mProject.segments.get(mCurrentIndex);
        mPlayedBeforeMs += segment.durationMs();
        int next = mCurrentIndex + 1;
        if (next >= mProject.segments.size()) {
            onPlaybackFinished();
        } else if (!promotePrefetchedToMain(next)) {
            // 没有可用的预加载播放器时才走完整的 prepare + seek（会有起播延迟）。
            playSegment(next);
        }
    }

    /**
     * 硬切（转场关闭 / completion 兜底）时复用已预加载好的下一镜头：
     * 直接把它转正、切换 Surface 可见性即可，省掉一次完整的 setDataSource + prepare + seek，
     * 这是片段之间出现停顿的最大来源。返回 false 表示没有可复用的预加载播放器。
     */
    private boolean promotePrefetchedToMain(int index) {
        if (mPrefetchedIndex != index || mIncomingPlayer == null || !mIncomingSeekDone) {
            return false;
        }
        MediaPlayer incoming = mIncomingPlayer;
        MediaPlayer old = mVideoPlayer;
        mVideoPlayer = incoming;
        mIncomingPlayer = null;
        mSegmentPrepared = true;
        mIncomingPrepared = false;
        mIncomingSeekDone = false;
        mPrefetchedIndex = -1;
        mPendingNextIndex = -1;
        mFadeProgress = 0f;
        mTransitioning = false;
        mCrossFadeArmed = false;
        mPrimeGeneration++;
        if (mFadeRunnable != null) {
            mHandler.removeCallbacks(mFadeRunnable);
            mFadeRunnable = null;
        }
        if (old != null && old != incoming) releasePlayer(old);

        SurfaceView previousActive = mActiveSurfaceView;
        mActiveSurfaceView = mIncomingSurfaceView;
        mIncomingSurfaceView = previousActive;
        mActiveSurfaceView.setAlpha(1f);
        mActiveSurfaceView.setTranslationX(0f);
        mActiveSurfaceView.setTranslationY(0f);
        mActiveSurfaceView.setScaleX(1f);
        mActiveSurfaceView.setScaleY(1f);
        mIncomingSurfaceView.setAlpha(0f);
        mIncomingSurfaceView.setTranslationX(0f);
        mIncomingSurfaceView.setTranslationY(0f);
        mIncomingSurfaceView.setScaleX(1f);
        mIncomingSurfaceView.setScaleY(1f);
        resetFlash();

        mCurrentIndex = index;
        mSelectedSegment = index;
        mTimelineAdapter.setSelectedIndex(index);
        mRecyclerTimeline.scrollToPosition(index);
        updateVolume();
        if (mPlaying) {
            try {
                incoming.start();
            } catch (Exception ignored) {
            }
            startTicker();
        } else {
            pausePlayer(incoming);
        }
        return true;
    }

    private void onPlaybackFinished() {
        mPlaying = false;
        releaseVideo();
        stopTicker();
        if (mMusicPlayer != null) {
            try {
                mMusicPlayer.pause();
            } catch (Exception ignored) {
            }
        }
        mImviPlay.setVisibility(View.VISIBLE);
        updateTimeText(mProject == null ? 0 : mProject.totalDurationMs());
    }

    private void startTicker() {
        stopTicker();
        mTicker = new Runnable() {
            @Override
            public void run() {
                if (!mPlaying || mProject == null || !mSegmentPrepared
                        || mVideoPlayer == null || mCurrentIndex >= mProject.segments.size()) {
                    return;
                }
                try {
                    EditSegment segment = mProject.segments.get(mCurrentIndex);
                    long pos = mVideoPlayer.getCurrentPosition();
                    long elapsed = mPlayedBeforeMs + Math.max(0, pos - segment.inMs);
                    updateTimeText(elapsed);
                    if (!mTransitioning && pos >= segment.outMs) {
                        nextSegment();
                        return;
                    }
                    long lead = effectiveTransitionMs();
                    // 只在镜头尾段预加载下一个镜头，避免整段都双解码造成掉帧。
                    // 提前量按镜头时长自适应：短镜头(本项目仅 1.2~3.3s)收窄窗口，
                    // 保证 prepare/seek/首帧预热的开销落在镜头尾部而非开头，错开当前镜头的首帧解码高峰。
                    long preloadLead = adaptivePreloadLeadMs(segment.durationMs(), lead);
                    if (!mTransitioning && mCurrentIndex + 1 < mProject.segments.size()
                            && mPrefetchedIndex != mCurrentIndex + 1
                            && pos >= segment.outMs - (lead + preloadLead)) {
                        preloadNextSegment();
                    }
                    if (!mTransitioning && lead > 0 && mCurrentIndex + 1 < mProject.segments.size()
                            && pos >= segment.outMs - lead) {
                        startCrossFade(mCurrentIndex + 1);
                    }
                } catch (Exception ignored) {
                }
                mHandler.postDelayed(this, TICK_INTERVAL_MS);
            }
        };
        mHandler.post(mTicker);
    }

    private void stopTicker() {
        if (mTicker != null) {
            mHandler.removeCallbacks(mTicker);
            mTicker = null;
        }
    }

    private void updateTimeText(long elapsed) {
        long total = mProject == null ? 0 : mProject.totalDurationMs();
        elapsed = Math.min(elapsed, total);
        // 显示精度只有秒，整秒未变时不刷新 TextView，避免每 40ms 触发一次主线程重绘。
        long second = elapsed / 1000;
        if (second == mLastShownSecond) {
            return;
        }
        mLastShownSecond = second;
        mTxviTime.setText(String.format(Locale.US, "%s / %s", format(elapsed), format(total)));
    }

    private String format(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private void updateVolume() {
        if (mProject == null) {
            return;
        }
        float voice = mProject.originalVoice ? 1f : 0f;
        if (mVideoPlayer != null) {
            float v = mTransitioning ? voice * (1f - mFadeProgress) : voice;
            mLastMainVol = setVolumeIfChanged(mVideoPlayer, v, mLastMainVol);
        }
        if (mIncomingPlayer != null) {
            float v = voice * mFadeProgress;
            mLastIncomingVol = setVolumeIfChanged(mIncomingPlayer, v, mLastIncomingVol);
        }
        if (mMusicPlayer != null) {
            // 音乐音量不随转场变化，只在原声开关切换时真正下发一次。
            float v = mProject.originalVoice ? 0.45f : 0.9f;
            mLastMusicVol = setVolumeIfChanged(mMusicPlayer, v, mLastMusicVol);
        }
    }

    /** 音量变化超过阈值才下发到 MediaPlayer，减少转场期间的 Binder 调用。 */
    private static float setVolumeIfChanged(MediaPlayer player, float v, float cached) {
        if (player == null || (cached >= 0f && Math.abs(v - cached) < 0.02f)) {
            return cached;
        }
        try {
            float clamped = Math.max(0f, Math.min(1f, v));
            player.setVolume(clamped, clamped);
            return clamped;
        } catch (Exception ignored) {
            return cached;
        }
    }

    /*------------------------------------------音乐------------------------------------------*/

    private void setupMusic() {
        releaseMusic();
        if (mProject == null) return;
        try {
            mMusicPlayer = new MediaPlayer();
            if (mProject.musicUri != null && !mProject.musicUri.isEmpty()) {
                mMusicPlayer.setDataSource(this, Uri.parse(mProject.musicUri));
            } else if (mProject.musicResId != 0) {
                mMusicPlayer.setDataSource(this, Uri.parse("android.resource://" + getPackageName() + "/" + mProject.musicResId));
            } else {
                releaseMusic();
                return;
            }
            mMusicPlayer.setLooping(true);
            mMusicPlayer.setOnPreparedListener(player -> {
                if (player != mMusicPlayer) return;
                mMusicPrepared = true;
                updateVolume();
                if (mPlaying) startMusic();
            });
            mMusicPlayer.setOnErrorListener((player, what, extra) -> {
                releaseMusic();
                return true;
            });
            mMusicPlayer.prepareAsync();
        } catch (Exception e) {
            releaseMusic();
        }
    }

    private void startMusic() {
        startMusic(mCurrentIndex < 0 ? 0 : mProject.startTimeMs(mCurrentIndex));
    }

    private void startMusic(long offsetMs) {
        if (mMusicPlayer == null || mProject == null) return;
        try {
            if (!mMusicPrepared) return;
            int duration = mMusicPlayer.getDuration();
            int seek = duration > 0 ? (int) (offsetMs % duration) : 0;
            mMusicPlayer.seekTo(seek);
            mMusicPlayer.start();
        } catch (Exception ignored) {
        }
    }

    private void releaseMusic() {
        mMusicPrepared = false;
        mLastMusicVol = -1f;
        if (mMusicPlayer != null) {
            try {
                mMusicPlayer.stop();
            } catch (Exception ignored) {
            }
            try {
                mMusicPlayer.release();
            } catch (Exception ignored) {
            }
            mMusicPlayer = null;
        }
    }

    private void releaseVideo() {
        cancelTransition();
        mSegmentPrepared = false;
        releasePlayer(mVideoPlayer);
        mVideoPlayer = null;
        mLastMainVol = -1f;
    }

    private void releaseIncomingPlayer() {
        mPrimeGeneration++; // 作废尚未执行的首帧预热任务，避免释放后回调误操作
        releasePlayer(mIncomingPlayer);
        mIncomingPlayer = null;
        mPrefetchedIndex = -1;
        mIncomingPrepared = false;
        mIncomingSeekDone = false;
        mLastIncomingVol = -1f;
    }

    private static void pausePlayer(MediaPlayer player) {
        if (player == null) return;
        try {
            player.pause();
        } catch (Exception ignored) {
        }
    }

    private static void releasePlayer(MediaPlayer player) {
        if (player == null) return;
        try {
            player.reset();
        } catch (Exception ignored) {
        }
        try {
            player.release();
        } catch (Exception ignored) {
        }
    }

    /*------------------------------------------交互------------------------------------------*/

    @OnClick({
            R.id.txvi_autoeditpreview_back,
            R.id.txvi_autoeditpreview_finish,
            R.id.btn_autoeditpreview_opening,
            R.id.btn_autoeditpreview_filter,
            R.id.btn_autoeditpreview_hd,
            R.id.btn_autoeditpreview_transition,
            R.id.btn_autoeditpreview_music,
            R.id.btn_autoeditpreview_voice,
            R.id.btn_autoeditpreview_regenerate,
            R.id.btn_autoeditpreview_delete,
            R.id.imvi_autoeditpreview_play,
            R.id.surface_autoeditpreview,
            R.id.btn_autoeditpreview_cancel_export,
    })
    @Override
    public void onClick(View v) {
        super.onClick(v);
        switch (v.getId()) {
            case R.id.txvi_autoeditpreview_back:
                if (mExporting) {
                    showMessage("导出进行中，可先取消导出");
                } else {
                    finish();
                }
                break;
            case R.id.txvi_autoeditpreview_finish:
                onExport();
                break;
            case R.id.btn_autoeditpreview_cancel_export:
                if (mExporting) {
                    mPresenter.cancelExport();
                    mTxviExport.setText("正在取消…");
                }
                break;
            case R.id.btn_autoeditpreview_opening:                                                 // 片头
                if (mProject != null) {
                    mProject.openingOn = !mProject.openingOn;
                    updateToggleViews();
                    mPresenter.saveProject(mProject);
                    if (mProject.openingOn && mPlaying) {
                        showOpeningIfNeeded();
                    } else {
                        mTxviOpening.setVisibility(View.GONE);
                    }
                }
                break;
            case R.id.btn_autoeditpreview_filter:                                                  // 滤镜
                if (mProject != null) {
                    mProject.filterOn = !mProject.filterOn;
                    updateToggleViews();
                    applyFilter();
                    mPresenter.saveProject(mProject);
                }
                break;
            case R.id.btn_autoeditpreview_transition:
                if (mProject != null) {
                    // 循环切换 8 种转场，最后一档关闭：点一下即可在预览中看到转场差异。
                    if (!mProject.transitionOn) {
                        mProject.transitionOn = true;
                        mProject.transitionType = 0;
                    } else if (mProject.transitionType + 1 < AutoEditTransition.count()) {
                        mProject.transitionType++;
                    } else {
                        mProject.transitionOn = false;
                    }
                    updateToggleViews();
                    mPresenter.saveProject(mProject);
                }
                break;
            case R.id.btn_autoeditpreview_hd:                                                      // HD
                new AlertDialog.Builder(this)
                        .setTitle("高清")
                        .setMessage("当前素材均取自本机相册，已是高清原片，无需从设备拉取转码。")
                        .setPositiveButton("知道了", null)
                        .show();
                break;
            case R.id.btn_autoeditpreview_music:                                                   // 选曲
                showMusicPicker();
                break;
            case R.id.btn_autoeditpreview_voice:                                                   // 原声
                if (mProject != null) {
                    mProject.originalVoice = !mProject.originalVoice;
                    updateToggleViews();
                    updateVolume();
                    mPresenter.saveProject(mProject);
                }
                break;
            case R.id.btn_autoeditpreview_regenerate:                                              // 重新生成
                int previousScheme = mProject != null ? mProject.scheme
                        : AutoEditEngine.schemeOf(mSeed);
                mSeed = AutoEditEngine.nextSeed(mSeed, previousScheme);
                buildProject(true);
                break;
            case R.id.btn_autoeditpreview_delete:                                                  // 删除片段
                deleteSelectedSegment();
                break;
            case R.id.imvi_autoeditpreview_play:                                                   // 播放/暂停
            case R.id.surface_autoeditpreview:                                                     // 播放/暂停
                togglePlay();
                break;
        }
    }

    private void togglePlay() {
        if (mProject == null) {
            return;
        }
        if (mPlaying) {
            mPlaying = false;
            pausePlayer(mVideoPlayer);
            pausePlayer(mIncomingPlayer);
            if (mMusicPlayer != null) {
                try {
                    mMusicPlayer.pause();
                } catch (Exception ignored) {
                }
            }
            stopTicker();
            mImviPlay.setVisibility(View.VISIBLE);
        } else {
            mPlaying = true;
            mImviPlay.setVisibility(View.GONE);
            if (mVideoPlayer == null) {
                startPlayback();
            } else {
                try {
                    mVideoPlayer.start();
                } catch (Exception ignored) {
                }
                if (mTransitioning && mIncomingSeekDone) {
                    // seek 已完成，直接接上转场（开播 + 淡入）；若正在转场动画中则只需开播。
                    if (mCrossFadeArmed) {
                        beginCrossFadeNow();
                    } else {
                        try {
                            mIncomingPlayer.start();
                        } catch (Exception ignored) {
                        }
                    }
                }
                if (mMusicPlayer != null) {
                    try {
                        mMusicPlayer.start();
                    } catch (Exception ignored) {
                    }
                }
                startTicker();
            }
        }
    }

    private void deleteSelectedSegment() {
        if (mProject == null) {
            return;
        }
        if (mProject.segments.size() <= 1) {
            showMessage("至少保留一个片段");
            return;
        }
        mProject.remove(mSelectedSegment);
        if (mSelectedSegment >= mProject.segments.size()) {
            mSelectedSegment = mProject.segments.size() - 1;
        }
        mTimelineAdapter.setData(mProject.segments);
        mTimelineAdapter.setSelectedIndex(mSelectedSegment);
        mPlaying = false;
        releaseVideo();
        stopTicker();
        startPlayback();
        mPresenter.saveProject(mProject);
        showMessage("已删除片段");
    }

    /** 选曲：曲库内置曲目（按曲目节奏模板卡点）+ 本地音乐入口。 */
    private void showMusicPicker() {
        MusicLibrary.Track[] tracks = MusicLibrary.tracks();
        String[] items = new String[tracks.length + 1];
        for (int i = 0; i < tracks.length; i++) {
            items[i] = MusicLibrary.labelOf(tracks[i]);
        }
        items[tracks.length] = "从本地选择音乐…";
        new AlertDialog.Builder(this)
                .setTitle("选择配乐")
                .setItems(items, (dialog, which) -> {
                    if (which == tracks.length) {
                        pickLocalMusic();
                    } else {
                        applyLibraryTrack(tracks[which]);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 切换曲库曲目：按该曲目的节奏模板重建时间轴并更新显示。 */
    private void applyLibraryTrack(MusicLibrary.Track track) {
        if (mProject == null || mClips == null || track == null) return;
        mMusicDisplayName = track.name;
        mMusicChanging = true; // 让 onProjectBuilt 保留用户的滤镜/片头/水印等开关设置
        AutoEditProject project = mPresenter.changeMusicTrack(mClips, mStyle, mSeed, track);
        if (project != null) {
            onProjectBuilt(project, 0, false);
            showMessage("已切换配乐：" + track.name);
        } else {
            mMusicChanging = false;
        }
    }

    private void pickLocalMusic() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("audio/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent, 2048);
        } catch (Exception e) {
            showMessage("无法打开音乐选择器");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 2048 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            if (mProject != null) {
                try {
                    getContentResolver().takePersistableUriPermission(data.getData(),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
                mMusicDisplayName = queryMusicName(data.getData());
                mMusicChanging = true;
                mLilaLoading.setVisibility(View.VISIBLE);
                mTxviLoading.setText("正在分析音乐节拍并重新卡点…");
                mPresenter.changeMusic(mClips, mStyle, mSeed, data.getData().toString());
            }
        }
    }

    @Override
    public void onItemClick(@NonNull View view, int viewType, @NonNull Object data, int position) {
        if (!(data instanceof EditSegment) || mProject == null) {
            return;
        }
        mSelectedSegment = position;
        mTimelineAdapter.setSelectedIndex(position);
        mPlaying = true;
        mImviPlay.setVisibility(View.GONE);
        mPlayedBeforeMs = 0;
        for (int i = 0; i < position; i++) {
            mPlayedBeforeMs += mProject.segments.get(i).durationMs();
        }
        playSegment(position);
        startMusic(mPlayedBeforeMs);
    }

    private void editSegment(EditSegment segment, int position) {
        if (mProject == null || position < 0 || position >= mProject.segments.size()) return;
        mSelectedSegment = position;
        mTimelineAdapter.setSelectedIndex(position);
        String[] actions = {"前移", "后移", "裁剪片段", "编辑片头", projectWatermarkLabel()};
        new AlertDialog.Builder(this)
                .setTitle("片段 " + (position + 1))
                .setItems(actions, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            moveSegment(position, -1);
                            break;
                        case 1:
                            moveSegment(position, 1);
                            break;
                        case 2:
                            showTrimDialog(segment, position);
                            break;
                        case 3:
                            showOpeningDialog();
                            break;
                        case 4:
                            mProject.watermarkOn = !mProject.watermarkOn;
                            mPresenter.saveProject(mProject);
                            showMessage(mProject.watermarkOn ? "已开启导出水印" : "已关闭导出水印");
                            break;
                    }
                })
                .show();
    }

    private String projectWatermarkLabel() {
        return mProject.watermarkOn ? "关闭水印" : "开启水印";
    }

    private void moveSegment(int position, int offset) {
        int target = position + offset;
        if (target < 0 || target >= mProject.segments.size()) {
            showMessage(offset < 0 ? "已经是第一个片段" : "已经是最后一个片段");
            return;
        }
        Collections.swap(mProject.segments, position, target);
        mSelectedSegment = target;
        mTimelineAdapter.setData(mProject.segments);
        mTimelineAdapter.setSelectedIndex(target);
        mPresenter.saveProject(mProject);
        restartAt(target);
    }

    private void showTrimDialog(EditSegment segment, int position) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding / 2, padding, 0);
        EditText start = new EditText(this);
        start.setHint("起点（毫秒）");
        start.setText(String.valueOf(segment.inMs));
        start.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText end = new EditText(this);
        end.setHint("终点（毫秒）");
        end.setText(String.valueOf(segment.outMs));
        end.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        layout.addView(start);
        layout.addView(end);
        new AlertDialog.Builder(this)
                .setTitle("裁剪片段（源时长 " + segment.clip.durationText() + "）")
                .setView(layout)
                .setPositiveButton("确定", (dialog, which) -> {
                    try {
                        long in = Long.parseLong(start.getText().toString());
                        long out = Long.parseLong(end.getText().toString());
                        if (in < 0 || out > segment.clip.durationMs || out - in < 1200L) {
                            showMessage("无效区间：至少 1.2 秒且不能超过源时长");
                            return;
                        }
                        segment.inMs = in;
                        segment.outMs = out;
                        mPresenter.saveProject(mProject);
                        restartAt(position);
                    } catch (Exception e) {
                        showMessage("请输入有效的毫秒数");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showOpeningDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(mProject.openingText);
        input.setSelection(input.getText().length());
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding / 2, padding, padding / 2);
        new AlertDialog.Builder(this)
                .setTitle("片头文案（最多 20 字）")
                .setView(input)
                .setPositiveButton("确定", (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    if (text.length() > 20) text = text.substring(0, 20);
                    mProject.openingText = text.isEmpty() ? "旅行漫记" : text;
                    mTxviOpening.setText(mProject.openingText);
                    mPresenter.saveProject(mProject);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void restartAt(int index) {
        mPlaying = true;
        mImviPlay.setVisibility(View.GONE);
        mPlayedBeforeMs = mProject.startTimeMs(index);
        playSegment(index);
        startMusic(mPlayedBeforeMs);
    }

    private String queryMusicName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) return cursor.getString(index);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return "本地音乐";
    }

    /*------------------------------------------导出------------------------------------------*/

    private void onExport() {
        if (mExporting || mProject == null) {
            return;
        }
        mExporting = true;
        mPresenter.saveProject(mProject);
        mPlaying = false;
        releaseVideo();
        stopTicker();
        if (mMusicPlayer != null) {
            try {
                mMusicPlayer.pause();
            } catch (Exception ignored) {
            }
        }
        mLilaExport.setVisibility(View.VISIBLE);
        mProgressExport.setProgress(0);
        mTxviExport.setText("正在生成影片…");

        File dir = new File(getExternalFilesDir(Environment.DIRECTORY_MOVIES), "AutoEdit");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String name = "TravelMemory_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        File output = new File(dir, name);
        mPresenter.export(mProject, output);
    }

    @Override
    public void onExportProgress(int percent, String message) {
        mProgressExport.setProgress(percent);
        mTxviExport.setText(message);
    }

    @Override
    public void onExportSuccess(File file) {
        mExporting = false;
        mLilaExport.setVisibility(View.GONE);
        // 友盟统计 - 自定义事件
        MobclickAgent.onEvent(getApplicationContext(), "auto_edit_export_success");

        // 发布到公共 Movies 目录：相册立即可见，且其它应用能读取，分享不再依赖 FileProvider。
        // 失败时降级保留私有目录文件，仍尝试用 FileProvider 分享。
        Uri galleryUri = null;
        try {
            galleryUri = publishToGallery(file);
            // 公共目录已有副本，删掉私有目录里的临时成片，避免占用双份空间。
            try { file.delete(); } catch (Exception ignored) { }
        } catch (Exception e) {
            galleryUri = null;
        }
        final Uri shareUri = galleryUri;
        String hint = shareUri != null
                ? "已保存到相册（Movies/小满自动编辑）：\n" + file.getName()
                : "已保存到应用私有目录（发布相册失败）：\n" + file.getAbsolutePath();

        new AlertDialog.Builder(this)
                .setTitle("影片已生成")
                .setMessage(hint)
                .setPositiveButton("分享", (dialog, which) -> shareVideo(shareUri, file))
                .setNegativeButton("完成", (dialog, which) -> finish())
                .show();
    }

    /**
     * 把成片写入公共 Movies 目录（MediaStore），相册立即可见，返回可被其它应用读取的 content Uri。
     * Android 10+ 用 RELATIVE_PATH + IS_PENDING；低版本走 DATA + 媒体扫描。
     */
    private Uri publishToGallery(File src) throws Exception {
        String name = src.getName();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        String relPath = Environment.DIRECTORY_MOVIES + "/小满自动编辑";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH, relPath);
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
        }
        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IllegalStateException("无法在相册中创建文件");
        try {
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new IllegalStateException("无法写入相册文件");
            FileInputStream in = new FileInputStream(src);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                in.close();
            }
            out.flush();
            out.close();
        } catch (Exception e) {
            getContentResolver().delete(uri, null, null);
            throw e;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Video.Media.IS_PENDING, 0);
            getContentResolver().update(uri, done, null, null);
        } else {
            MediaScannerConnection.scanFile(this,
                    new String[]{Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_MOVIES).getAbsolutePath()
                            + "/小满自动编辑/" + name},
                    new String[]{"video/mp4"}, null);
        }
        return uri;
    }

    @Override
    public void onExportFailed(String message) {
        mExporting = false;
        mLilaExport.setVisibility(View.GONE);
        if (message != null && message.contains("取消")) {
            showMessage("已取消导出");
        } else {
            showMessage("生成失败：" + message);
        }
    }

    private void shareVideo(Uri galleryUri, File fallback) {
        try {
            // 优先用 MediaStore 的 content Uri（公共目录，任何应用都能读，不受包名路径限制）；
            // 发布相册失败时才退回 FileProvider 指向私有文件。
            Uri uri = galleryUri != null ? galleryUri : FileProvider.getUriForFile(this,
                    getPackageName() + ".provider.FileProvider", fallback);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("video/mp4");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ArmsUtils.startActivity(Intent.createChooser(intent, "分享影片"));
        } catch (Exception e) {
            showMessage("分享失败：" + e.getMessage());
        }
    }

    /*------------------------------------------生命周期------------------------------------------*/

    private boolean mBaseSurfaceReady;
    private boolean mOverlaySurfaceReady;

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        if (holder == mSurfaceView.getHolder()) {
            mBaseSurfaceReady = true;
        } else {
            mOverlaySurfaceReady = true;
        }
        mSurfaceReady = mBaseSurfaceReady && mOverlaySurfaceReady;
        if (mSurfaceReady && mProject != null && !mExporting) {
            startPlayback();
        }
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        if (holder == mSurfaceView.getHolder()) {
            mBaseSurfaceReady = false;
        } else {
            mOverlaySurfaceReady = false;
        }
        mSurfaceReady = false;
        releaseVideo();
    }

    @Override
    protected void onPause() {
        if (mPlaying) {
            togglePlay();
        }
        if (mProject != null) mPresenter.saveProject(mProject);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (mProject != null && !mExporting) mPresenter.saveProject(mProject);
        stopTicker();
        if (mOpeningHider != null) {
            mHandler.removeCallbacks(mOpeningHider);
        }
        releaseVideo();
        releaseMusic();
        super.onDestroy();
    }

    @Override
    public void showMessage(@NonNull String message) {
        checkNotNull(message);
        ArmsUtils.snackbarText(message);
    }

    @Override
    public android.app.Activity getActivity() {
        return this;
    }
}
