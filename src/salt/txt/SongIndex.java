package salt.txt;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** 只根据本地曲库已收录的歌曲匹配。每个键保存唯一 ID 或冲突标记，绝不按遍历顺序选第一首。 */
final class SongIndex {
    record CandidateMatch(PlaylistText.Track track, int score, String reason) {}

    private record Entry(
        PlaylistText.Track track,
        String normTitle,
        String baseTitle,
        String normArtist,
        Set<String> artists,
        String normStem,
        String baseStem,
        String fileA,
        String fileB
    ) {}

    private static final Pattern AUDIO = Pattern.compile("(?i)\\.(mp3|flac|m4a|m4b|aac|ogg|oga|opus|wav|wave|ape|wma|alac|aiff?|mp[24]|dsf|dff|wv|tak|tta|ac3|dts|mka|m4p|amr|mid|midi|webm)$");
    private static final Pattern PREFIX = Pattern.compile("^(?:\\[\\d{1,4}\\]|\\d{1,4}[.、)．]|\\d{1,3}\\s+-\\s+)\\s*");
    private static final Pattern SPACE = Pattern.compile("(?U)\\s+");
    private static final Pattern DASH = Pattern.compile(" *[-‐‑‒–—―−|]+ *");
    private static final Pattern FLEX_SPLIT = Pattern.compile("(?:\\s+[-‐‑‒–—―−|]+\\s*|\\s*[-‐‑‒–—―−|]+\\s+|\\t+)");
    private static final Pattern BRACKETS = Pattern.compile("\\s*(?:\\([^()]*\\)|（[^（）]*）|\\[[^\\[\\]]*\\]|【[^【】]*】)\\s*");
    private static final Pattern ARTIST_SPLIT = Pattern.compile("(?i)\\s*(?:[,，、/／&＆;；+×]|\\bfeat\\.?|\\bft\\.?|\\bwith\\b|\\bvs\\.?|\\s+x\\s+)\\s*");
    private static final Pattern LINK = Pattern.compile("(?i)^[a-z][a-z0-9+.\\-]*://");
    private static final String MANY = "";
    private static final int MAX_SUGGESTIONS = 12;

    private final Map<String, String> tags = new HashMap<>(), files = new HashMap<>();
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, List<Entry>> byTitle = new HashMap<>();
    private final Map<String, List<Entry>> byBaseTitle = new HashMap<>();

    private static String key(String raw) {
        if (raw == null) return "";
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        s = s.replace("《", "").replace("》", "").replace('\t', '|');
        s = SPACE.matcher(s).replaceAll(" ").replace(" (", "(").replace("( ", "(").replace(" )", ")");
        return DASH.matcher(s).replaceAll("-").strip();
    }

    private static String baseName(String normalized) {
        if (normalized == null || normalized.isEmpty()) return "";
        String stripped = SPACE.matcher(BRACKETS.matcher(normalized).replaceAll(" ")).replaceAll(" ").strip();
        return stripped.isEmpty() ? normalized : stripped;
    }

    private static String cleanNumber(String text) {
        return PREFIX.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).strip()).replaceFirst("").strip();
    }

    private static Set<String> splitArtists(String raw) {
        if (raw == null || raw.isBlank()) return Set.of();
        String norm = Normalizer.normalize(raw, Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT);
        norm = norm.replace("《", "").replace("》", "");
        Set<String> out = new LinkedHashSet<>();
        for (String part : ARTIST_SPLIT.split(norm)) {
            String cleaned = key(part);
            if (!cleaned.isEmpty()) out.add(cleaned);
        }
        String whole = key(norm);
        if (out.isEmpty() && !whole.isEmpty()) out.add(whole);
        return out;
    }

    private static String[] splitPair(String text) {
        if (text == null || text.isBlank()) return null;
        String clean = cleanNumber(text).replace("《", "").replace("》", "");
        String[] parts = FLEX_SPLIT.split(clean, 2);
        if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
            return new String[]{parts[0].strip(), parts[1].strip()};
        }
        int dash = clean.indexOf('-');
        if (dash > 0 && dash < clean.length() - 1) {
            String left = clean.substring(0, dash).strip();
            String right = clean.substring(dash + 1).strip();
            if (!left.isEmpty() && !right.isEmpty()) return new String[]{left, right};
        }
        return null;
    }

    private static void index(Map<String, String> map, String key, String id) {
        if (!key.isBlank()) map.merge(key, id, (a, b) -> a.equals(b) ? a : MANY);
    }

    private static void indexEntry(Map<String, List<Entry>> map, String key, Entry entry) {
        if (!key.isBlank()) map.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
    }

    private void pair(String title, String artist, String id) {
        if (title.isBlank() || artist.isBlank()) return;
        index(tags, artist + "-" + title, id);
        index(tags, title + "-" + artist, id);
    }

    void add(PlaylistText.Track track, String filename) {
        var id = track.id();
        String title = key(track.title());
        String artist = key(track.artist());
        String stemRaw = AUDIO.matcher(filename).replaceFirst("");
        String stem = key(stemRaw);
        index(tags, title, id);
        pair(title, artist, id);
        index(files, stem, id);
        String plain = cleanNumber(stemRaw);
        var simple = key(plain);
        index(files, simple, id);
        String fileA = "", fileB = "";
        String[] pair = splitPair(plain);
        if (pair != null) {
            fileA = key(pair[0]);
            fileB = key(pair[1]);
        }
        if (title.isBlank() || title.equals(stem)) {
            int split = plain.indexOf(" - ");
            if (split > 0) {
                String first = key(plain.substring(0, split)), last = key(plain.substring(split + 3));
                index(files, last.equals(artist) ? first : last, id);
                index(files, last + "-" + first, id);
            }
        }

        String baseTitle = baseName(title);
        String baseStem = baseName(simple);
        Set<String> artistSet = new LinkedHashSet<>(splitArtists(track.artist()));
        Entry entry = new Entry(track, title, baseTitle, artist, Set.copyOf(artistSet), simple, baseStem, fileA, fileB);
        entries.add(entry);
        Set<String> titleKeys = new LinkedHashSet<>();
        if (!title.isEmpty()) titleKeys.add(title);
        if (!simple.isEmpty()) titleKeys.add(simple);
        if (!fileA.isEmpty()) titleKeys.add(fileA);
        if (!fileB.isEmpty()) titleKeys.add(fileB);
        for (String tk : titleKeys) indexEntry(byTitle, tk, entry);

        Set<String> baseKeys = new LinkedHashSet<>();
        if (!baseTitle.isEmpty()) baseKeys.add(baseTitle);
        if (!baseStem.isEmpty()) baseKeys.add(baseStem);
        if (!fileA.isEmpty()) baseKeys.add(baseName(fileA));
        if (!fileB.isEmpty()) baseKeys.add(baseName(fileB));
        for (String bk : baseKeys) indexEntry(byBaseTitle, bk, entry);
    }

    // null 表示无候选，空串表示不唯一。保留 Live、翻唱、伴奏等版本信息。
    private String lookup(String name) {
        String byTag = tags.get(name);
        return byTag != null ? byTag : files.get(name);
    }

    String find(String raw, String filename) {
        String query = raw.strip();
        if (query.length() >= 2 && query.startsWith("\"") && query.endsWith("\""))
            query = query.substring(1, query.length() - 1).strip();
        if (query.length() > 4096 || (LINK.matcher(query).find() && !query.regionMatches(true, 0, "file:", 0, 5)))
            return null;
        // 先按完整文字查找，保留歌名中的斜线、冒号和问号。
        String named = matchText(query);
        if (named != null || filename == null || filename.equals(query)) return named;
        if (query.indexOf('/') >= 0 || query.indexOf('\\') >= 0) {
            if (!AUDIO.matcher(filename).find() && !query.startsWith("/") && !query.contains("\\")) return null;
        }
        return matchText(filename);
    }

    static String stripExtension(String filename) {
        return AUDIO.matcher(filename).replaceFirst("");
    }

    private String matchText(String text) {
        String name = key(text);
        String value = lookup(name);
        if (value != null) return value;
        String simple = key(cleanNumber(AUDIO.matcher(text).replaceFirst("")));
        return simple.equals(name) ? null : lookup(simple);
    }

    /** 为未精确命中的条目检索相似候选歌曲（不修改精确匹配语义）。 */
    List<CandidateMatch> suggest(String raw, String filename, Set<String> excludeIds) {
        if (raw == null || raw.isBlank()) return List.of();
        String query = raw.strip();
        if (query.length() >= 2 && query.startsWith("\"") && query.endsWith("\""))
            query = query.substring(1, query.length() - 1).strip();
        if (query.isEmpty() || query.length() > 4096
                || (LINK.matcher(query).find() && !query.regionMatches(true, 0, "file:", 0, 5))) {
            return List.of();
        }
        String text = filename != null && (query.indexOf('/') >= 0 || query.indexOf('\\') >= 0) && AUDIO.matcher(filename).find()
                ? filename : query;
        String cleanStem = cleanNumber(stripExtension(text));
        String fullNorm = key(cleanStem);
        if (fullNorm.isEmpty()) return List.of();

        // 构造 (qTitle, qArtists) 查询假设：纯文字、正序(artist-title)、反序(title-artist)。
        record QueryForm(String title, String baseTitle, Set<String> artists, boolean hasArtist) {}
        List<QueryForm> forms = new ArrayList<>(3);
        String[] pair = splitPair(cleanStem);
        if (pair != null) {
            String left = key(pair[0]), right = key(pair[1]);
            if (!left.isEmpty() && !right.isEmpty()) {
                forms.add(new QueryForm(left, baseName(left), splitArtists(pair[1]), true));
                forms.add(new QueryForm(right, baseName(right), splitArtists(pair[0]), true));
            }
        }
        forms.add(new QueryForm(fullNorm, baseName(fullNorm), Set.of(), false));

        // 优先从索引收集候选，再做精确评分。
        Set<Entry> pool = new LinkedHashSet<>();
        boolean exactTitleFound = false;
        for (QueryForm f : forms) {
            var exact = byTitle.get(f.title());
            if (exact != null && !exact.isEmpty()) {
                pool.addAll(exact);
                exactTitleFound = true;
            }
            var base = byBaseTitle.get(f.baseTitle());
            if (base != null) pool.addAll(base);
        }

        // 若索引未命中或条目较少，补充高相似度模糊扫描（限制最大扫描避免超大曲库卡顿）。
        if (!exactTitleFound || pool.size() < 4) {
            int limit = Math.min(entries.size(), 12000);
            for (int i = 0; i < limit; i++) {
                Entry e = entries.get(i);
                if (pool.contains(e)) continue;
                for (QueryForm f : forms) {
                    if (isFuzzyCandidate(f.baseTitle(), e)) {
                        pool.add(e);
                        break;
                    }
                }
            }
        }

        Map<String, CandidateMatch> bestById = new HashMap<>();
        for (Entry e : pool) {
            if (excludeIds.contains(e.track().id())) continue;
            CandidateMatch best = null;
            for (QueryForm f : forms) {
                CandidateMatch scored = score(e, f.title(), f.baseTitle(), f.artists(), f.hasArtist(), fullNorm);
                if (scored != null && (best == null || scored.score() > best.score())) {
                    best = scored;
                }
            }
            if (best != null) {
                String id = e.track().id();
                CandidateMatch prev = bestById.get(id);
                if (prev == null || best.score() > prev.score()) bestById.put(id, best);
            }
        }
        if (bestById.isEmpty()) return List.of();
        List<CandidateMatch> ranked = new ArrayList<>(bestById.values());
        ranked.sort(Comparator.comparingInt(CandidateMatch::score).reversed()
                .thenComparing(m -> m.track().path() == null ? "" : m.track().path(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(m -> m.track().id()));
        return ranked.size() > MAX_SUGGESTIONS ? List.copyOf(ranked.subList(0, MAX_SUGGESTIONS)) : List.copyOf(ranked);
    }

    private static boolean artistOverlap(Set<String> queryArtists, Entry e, String matchedSide) {
        if (queryArtists.isEmpty()) return false;
        Set<String> entryArtists = new LinkedHashSet<>(e.artists());
        if (matchedSide != null) {
            // 无标签纯文件名：把另一侧也按多制作人拆分参与比对。
            String other = matchedSide.equals("A") ? e.fileB() : matchedSide.equals("B") ? e.fileA() : "";
            if (!other.isEmpty()) entryArtists.addAll(splitArtists(other));
        }
        if (entryArtists.isEmpty()) return false;
        for (String qa : queryArtists) {
            if (qa.isEmpty()) continue;
            for (String ea : entryArtists) {
                if (ea.isEmpty()) continue;
                if (qa.equals(ea)) return true;
                if (qa.length() >= 2 && ea.length() >= 2 && (ea.contains(qa) || qa.contains(ea))) return true;
            }
        }
        return false;
    }

    private static boolean exactArtistMatch(Set<String> queryArtists, Entry e, String matchedSide) {
        if (queryArtists.isEmpty()) return false;
        String joined = String.join("-", queryArtists);
        if (!e.normArtist().isEmpty() && (e.normArtist().equals(joined)
                || (queryArtists.size() == 1 && e.normArtist().equals(queryArtists.iterator().next())))) {
            return true;
        }
        if (matchedSide != null) {
            String other = matchedSide.equals("A") ? e.fileB() : matchedSide.equals("B") ? e.fileA() : "";
            if (!other.isEmpty() && queryArtists.size() == 1 && other.equals(queryArtists.iterator().next())) {
                return true;
            }
        }
        return false;
    }

    private static CandidateMatch score(Entry e, String qTitle, String qBase, Set<String> qArtists,
                                        boolean hasArtist, String fullNorm) {
        // 识别歌名精确相等的情形。
        String matchedSide = null;
        boolean exactTitle = false;
        if (!e.normTitle().isEmpty() && e.normTitle().equals(qTitle)) {
            exactTitle = true;
        } else if (!e.fileA().isEmpty() && e.fileA().equals(qTitle)) {
            exactTitle = true;
            matchedSide = "A";
        } else if (!e.fileB().isEmpty() && e.fileB().equals(qTitle)) {
            exactTitle = true;
            matchedSide = "B";
        } else if (!e.normStem().isEmpty() && e.normStem().equals(fullNorm)) {
            exactTitle = true;
        }

        if (exactTitle) {
            if (!hasArtist) {
                return new CandidateMatch(e.track(), 84, "同名曲目，请选择");
            }
            if (exactArtistMatch(qArtists, e, matchedSide)) {
                return new CandidateMatch(e.track(), 100, "同名多首可选");
            }
            if (artistOverlap(qArtists, e, matchedSide)) {
                return new CandidateMatch(e.track(), 92, "多制作人/合作歌手");
            }
            return new CandidateMatch(e.track(), 84, "歌名相同，歌手不同");
        }

        // 去括号版本后缀后核心歌名相同（如 音乐1 ↔ 音乐1 (Live)）。
        if (!qBase.isEmpty() && qBase.length() >= 1) {
            String baseMatchedSide = null;
            boolean baseExact = false;
            if (!e.baseTitle().isEmpty() && e.baseTitle().equals(qBase)) {
                baseExact = true;
            } else if (!e.fileA().isEmpty() && baseName(e.fileA()).equals(qBase)) {
                baseExact = true;
                baseMatchedSide = "A";
            } else if (!e.fileB().isEmpty() && baseName(e.fileB()).equals(qBase)) {
                baseExact = true;
                baseMatchedSide = "B";
            } else if (!e.baseStem().isEmpty() && e.baseStem().equals(qBase)) {
                baseExact = true;
            }
            if (baseExact) {
                int bonus = hasArtist && artistOverlap(qArtists, e, baseMatchedSide) ? 6 : 0;
                return new CandidateMatch(e.track(), 74 + bonus, "版本信息不同");
            }
        }

        // 模糊歌名相似度（核心歌名长度 >= 2，避免短词误报）。
        double sim = bestSimilarity(qBase, e);
        if (sim >= 0.72) {
            int bonus = hasArtist && artistOverlap(qArtists, e, null) ? 8 : 0;
            int points = 62 + (int) Math.round((sim - 0.72) / 0.28 * 8) + bonus;
            return new CandidateMatch(e.track(), points, "歌名相似");
        }
        return null;
    }

    private static boolean isFuzzyCandidate(String qBase, Entry e) {
        if (qBase.length() < 2) return false;
        return bestSimilarity(qBase, e) >= 0.72;
    }

    private static double bestSimilarity(String qBase, Entry e) {
        if (qBase.length() < 2) return 0;
        double best = 0;
        if (!e.baseTitle().isEmpty()) best = Math.max(best, similarity(qBase, e.baseTitle()));
        if (!e.baseStem().isEmpty()) best = Math.max(best, similarity(qBase, e.baseStem()));
        if (!e.fileA().isEmpty()) best = Math.max(best, similarity(qBase, baseName(e.fileA())));
        if (!e.fileB().isEmpty()) best = Math.max(best, similarity(qBase, baseName(e.fileB())));
        return best;
    }

    private static double similarity(String a, String b) {
        if (a.length() < 2 || b.length() < 2) return 0;
        if (a.equals(b)) return 1.0;
        int min = Math.min(a.length(), b.length());
        int max = Math.max(a.length(), b.length());
        if ((double) min / max < 0.5) return 0;
        // 包含关系且长度比例合理（至少 0.5）。
        if (a.contains(b) || b.contains(a)) {
            return Math.max(0.75, (double) min / max);
        }
        if (max > 80) return 0;
        int dist = levenshtein(a, b);
        return 1.0 - (double) dist / max;
    }

    private static int levenshtein(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }
}
