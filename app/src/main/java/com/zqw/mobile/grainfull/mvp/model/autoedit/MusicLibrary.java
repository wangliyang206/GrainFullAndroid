package com.zqw.mobile.grainfull.mvp.model.autoedit;

import com.zqw.mobile.grainfull.R;

/**
 * Description:内置曲库（对齐 APK 的 6 大音乐分类与逐曲节奏模板）。
 *
 * 逆向依据：DJI APK 的 music.cfg 有 39 首曲、6 大分类（激进/欢快/时尚/史诗/温和/运动），
 * music2.cfg 定义分类；每首曲通过 short_template 绑定自己的镜头切点序列。
 * 本项目不能搬运 APK 自有版权音乐，内置曲目只用工程现有的合规素材；
 * 曲库做成"分类 + 曲目 + 节奏模板权重"的数据结构，未来新增合规音乐只需
 * 添加一个 raw 资源与一条 Track 配置，无需改动选曲与卡点代码。
 */
public final class MusicLibrary {

    /** 6 大分类，名称对齐 APK music2.cfg 的分类口径。 */
    public enum Category {
        RECOMMEND("推荐"), AGGRESSIVE("激进"), CHEERFUL("欢快"),
        FASHION("时尚"), EPIC("史诗"), GENTLE("温和"), SPORTS("运动");

        public final String label;

        Category(String label) {
            this.label = label;
        }
    }

    public static class Track {
        public final String name;
        public final Category category;
        public final int musicResId;
        /** 该曲绑定的节奏模板索引（RhythmTemplate 的 scheme）。 */
        public final int rhythmScheme;
        /** 该曲的显示 BPM（无分析时的兜底，对齐 APK 内置节拍口径）。 */
        public final int bpm;

        Track(String name, Category category, int musicResId, int rhythmScheme, int bpm) {
            this.name = name;
            this.category = category;
            this.musicResId = musicResId;
            this.rhythmScheme = rhythmScheme;
            this.bpm = bpm;
        }
    }

    /**
     * 可用曲目。当前工程仅有两首完整配乐素材；两首曲分别绑定不同节奏模板，
     * 体现 APK "逐曲不同 short_template" 的行为。短音效（beep/hit 等）不作为配乐。
     */
    private static final Track[] TRACKS = {
            new Track("旅途之光 · 轻快", Category.RECOMMEND, R.raw.demo_1, 0, 100),
            new Track("一路向前 · 奋进", Category.SPORTS, R.raw.one_line_to_end, 1, 112),
            new Track("晨曦漫步 · 舒缓", Category.GENTLE, R.raw.demo_1, 2, 72),
            new Track("城市律动 · 电子", Category.FASHION, R.raw.one_line_to_end, 3, 128),
            new Track("远方召唤 · 史诗", Category.EPIC, R.raw.demo_1, 0, 78),
            new Track("欢聚时刻 · 明快", Category.CHEERFUL, R.raw.one_line_to_end, 1, 118),
            new Track("逐梦前行 · 激昂", Category.AGGRESSIVE, R.raw.demo_1, 2, 118)
    };

    private MusicLibrary() {
    }

    public static Track[] tracks() {
        return TRACKS;
    }

    public static int size() {
        return TRACKS.length;
    }

    /** 按资源 id 找曲目，返回 null 表示非曲库曲目（本地音乐）。 */
    public static Track findByResId(int resId) {
        for (Track track : TRACKS) {
            if (track.musicResId == resId) return track;
        }
        return null;
    }

    /** 选曲列表的显示文本（分类 · 名称）。 */
    public static String labelOf(Track track) {
        return track.category.label + " · " + track.name;
    }
}
