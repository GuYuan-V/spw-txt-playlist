package salt.txt;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** 只根据本地曲库已收录的歌曲匹配。每个键保存唯一 ID 或冲突标记，绝不按遍历顺序选第一首。 */
final class SongIndex {
    private static final Pattern AUDIO = Pattern.compile("(?i)\\.(mp3|flac|m4a|m4b|aac|ogg|oga|opus|wav|wave|ape|wma|alac|aiff?|mp[24]|dsf|dff|wv|tak|tta|ac3|dts|mka|m4p|amr|mid|midi|webm)$");
    private static final Pattern PREFIX = Pattern.compile("^(?:\\[\\d{1,4}\\]|\\d{1,4}[.、)．]|\\d{1,3}\\s+-\\s+)\\s*");
    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    private static final Pattern DASH = Pattern.compile(" *[-‐‑‒–—―−|]+ *");
    private static final Pattern LINK = Pattern.compile("(?i)^[a-z][a-z0-9+.\\-]*://");
    private static final String MANY = "";
    private final Map<String,String> tags = new HashMap<>(), files = new HashMap<>();

    private static String key(String raw) {
        if (raw == null) return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        s = s.replace("《","").replace("》","").replace('\t','|');
        s = SPACE.matcher(s).replaceAll(" ").replace(" (","(").replace("( ","(").replace(" )",")");
        return DASH.matcher(s).replaceAll("-").strip();
    }

    private static String cleanNumber(String text) {
        return PREFIX.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC).strip()).replaceFirst("").strip();
    }

    private static void index(Map<String,String> map, String key, String id) {
        if (!key.isBlank()) map.merge(key,id,(a,b) -> a.equals(b) ? a : MANY);
    }

    private void pair(String title, String artist, String id) {
        if (title.isBlank() || artist.isBlank()) return;
        index(tags,artist+"-"+title,id);
        index(tags,title+"-"+artist,id);
    }

    void add(PlaylistText.Track track, String filename) {
        var id = track.id();
        String title = key(track.title());
        String artist = key(track.artist());
        String stem = key(AUDIO.matcher(filename).replaceFirst(""));
        index(tags,title,id);
        pair(title,artist,id);
        index(files,stem,id);
        var simple = key(cleanNumber(AUDIO.matcher(filename).replaceFirst("")));
        index(files,simple,id);
        if (title.isBlank() || title.equals(stem)) {
            String plain = cleanNumber(AUDIO.matcher(filename).replaceFirst(""));
            int split = plain.indexOf(" - ");
            if (split > 0) {
                String first = key(plain.substring(0,split)), last = key(plain.substring(split+3));
                index(files,last.equals(artist) ? first : last,id);
                index(files,last+"-"+first,id);
            }
        }
    }

    // null 表示无候选，空串表示不唯一。保留 Live、翻唱、伴奏等版本信息。
    private String lookup(String name) {
        String byTag = tags.get(name);
        return byTag != null ? byTag : files.get(name);
    }

    String find(String raw, String filename) {
        String query = raw.strip();
        if (query.length()>=2 && query.startsWith("\"") && query.endsWith("\""))
            query = query.substring(1,query.length()-1).strip();
        if (query.length() > 4096 || (LINK.matcher(query).find() && !query.regionMatches(true,0,"file:",0,5)))
            return null;
        // 先按完整文字查找，保留歌名中的斜线、冒号和问号。
        String named = matchText(query);
        if (named != null || filename == null || filename.equals(query)) return named;
        if (query.indexOf('/')>=0 || query.indexOf('\\')>=0) {
            if (!AUDIO.matcher(filename).find() && !query.startsWith("/") && !query.contains("\\")) return null;
        }
        return matchText(filename);
    }

    private String matchText(String text) {
        String name = key(text);
        String value = lookup(name);
        if (value != null) return value;
        String simple = key(cleanNumber(AUDIO.matcher(text).replaceFirst("")));
        return simple.equals(name) ? null : lookup(simple);
    }
}
