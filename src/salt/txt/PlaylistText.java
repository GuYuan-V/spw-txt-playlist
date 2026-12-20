package salt.txt;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;

import static java.nio.charset.StandardCharsets.*;

/** 手机端 TXT、手写歌单和粘贴内容共用匹配流程，不访问清单里的文件或网络位置。 */
final class PlaylistText {
    record Track(String id, String path, String title, String artist) {
        Track(String id, String path) { this(id, path, "", ""); }
    }
    record Issue(int line, String text, String reason) {}
    record Result(List<String> ids, List<Issue> issues, int duplicates, String encoding, Map<String, String> named) {
        Result(List<String> ids, List<Issue> issues, int duplicates, String encoding) {
            this(ids, issues, duplicates, encoding, Map.of());
        }
    }
    private record Decoded(String text, String encoding) {}
    private record Candidate(String id, Path path) {}

    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LINES = 200_000;

    private PlaylistText() {}

    static Result read(Path txt, List<Track> library) throws IOException {
        return scan(decode(txt),txt.toAbsolutePath().getParent(),library);
    }

    static Result readText(String text, List<Track> library) throws IOException {
        if (text == null || text.isBlank()) throw new IOException("请先输入歌名，每行一首。");
        if (text.length() > MAX_BYTES || text.getBytes(UTF_8).length > MAX_BYTES)
            throw new IOException("内容超过 16 MiB，请分批导入。");
        if (text.indexOf(0) >= 0) throw new IOException("输入中有空字符，请粘贴纯文本。");
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return scan(new Decoded(text,"文本"),null,library);
    }

    private static Result scan(Decoded decoded, Path base, List<Track> library) throws IOException {
        // Windows Path 自带大小写不敏感的比较。只在同名文件之间比较目录。
        Map<Path, List<Candidate>> index = new HashMap<>();
        var names = new SongIndex();
        Map<String,String> named = new HashMap<>();
        for (Track track : library) {
            if (track.id() == null || track.id().isBlank()) continue;
            try {
                Path path = key(localFile(track.path()));
                names.add(track,path.getFileName().toString());
                index.computeIfAbsent(path.getFileName(), k -> new ArrayList<>())
                        .add(new Candidate(track.id(), path));
            } catch (IllegalArgumentException ignored) {
                // 非本地曲目不能用于匹配。其余曲目仍可正常导入。
            }
        }

        Set<String> ids = new LinkedHashSet<>();
        List<Issue> issues = new ArrayList<>();
        int duplicates = 0;
        int line = 0;
        var lines = decoded.text().lines().iterator();
        while (lines.hasNext()) {
            if (++line > MAX_LINES) throw new IOException("歌单超过 20 万行，请分批导入");
            String raw = lines.next();
            if (raw.isBlank()) continue;
            Path requested = null;
            try {
                requested = key(parse(raw));
            } catch (IllegalArgumentException ignored) {
                // 歌名可以含 Windows 路径中不允许的标点。
            }
            var candidates = requested == null ? null : index.get(requested.getFileName());
            String id = candidates != null ? match(requested,base,candidates)
                    : names.find(raw,requested == null ? null : requested.getFileName().toString());
            if (id == null && candidates == null) issues.add(new Issue(line,raw,"本地曲库未匹配到歌曲"));
            else if (id == null || id.isEmpty()) issues.add(new Issue(line,raw,"同名曲目不唯一，请补充歌手或路径"));
            else if (!ids.add(id)) duplicates++;
            else if (candidates == null) named.put(id,raw.strip());
        }
        return new Result(List.copyOf(ids), List.copyOf(issues), duplicates, decoded.encoding(), Map.copyOf(named));
    }

    private static Path key(Path path) {
        return Path.of(Normalizer.normalize(path.toString(), Normalizer.Form.NFC));
    }

    private static String match(Path requested, Path base, List<Candidate> candidates) {
        if (candidates.size() == 1) return candidates.getFirst().id();
        // 安卓绝对路径在 Windows 下没有盘符，不能擅自补上 TXT 所在盘符。
        Path exact = base != null && requested.getRoot() == null ? key(base.resolve(requested).normalize()) : requested;
        String id = null;
        int best = 0;
        for (Candidate candidate : candidates) {
            Path path = candidate.path();
            int score = path.equals(exact) ? Integer.MAX_VALUE : commonSuffix(path, requested);
            if (score > best) {
                best = score;
                id = candidate.id();
            } else if (score == best && !candidate.id().equals(id)) {
                id = null;
            }
        }
        return id;
    }

    private static int commonSuffix(Path a, Path b) {
        int i = a.getNameCount(), j = b.getNameCount(), n = 0;
        while (n < i && n < j && a.getName(i - n - 1).equals(b.getName(j - n - 1))) n++;
        return n;
    }

    private static Decoded decode(Path txt) throws IOException {
        byte[] data;
        try (var input = Files.newInputStream(txt)) {
            data = input.readNBytes(MAX_BYTES + 1);
        }
        if (data.length > MAX_BYTES) throw new IOException("歌单超过 16 MiB，请分批导入");
        ByteBuffer bytes = ByteBuffer.wrap(data);
        Charset charset = UTF_8;
        if (bytes.remaining() >= 2 && bytes.getShort(0) == (short) 0xFFFE) {
            charset = UTF_16LE;
            bytes.position(2);
        } else if (bytes.remaining() >= 2 && bytes.getShort(0) == (short) 0xFEFF) {
            charset = UTF_16BE;
            bytes.position(2);
        } else if (bytes.remaining() >= 3 && bytes.getShort(0) == (short) 0xEFBB && data[2] == (byte) 0xBF) {
            bytes.position(3);
        }
        String text;
        try {
            int start = bytes.position();
            try {
                text = charset.newDecoder().decode(bytes).toString();
            } catch (CharacterCodingException e) {
                if (start != 0 || !Charset.isSupported("GB18030")) throw e;
                charset = Charset.forName("GB18030");
                text = charset.newDecoder().decode(bytes.rewind()).toString();
            }
        } catch (CharacterCodingException e) {
            throw new IOException("无法识别 TXT 编码，请另存为 UTF-8 后重试", e);
        }
        if (text.indexOf(0) >= 0) throw new IOException("内容含空字符，请确认是 UTF-8 文本或带 BOM 的 UTF-16 文本");
        return new Decoded(text, charset.name());
    }

    private static Path parse(String raw) {
        if (raw == null || raw.isBlank() || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0)
            throw new IllegalArgumentException("路径为空或包含换行");
        String text = raw.strip();
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\""))
            text = text.substring(1, text.length() - 1);
        if (text.regionMatches(true, 0, "file:", 0, 5)) {
            URI uri = URI.create(text.replace(" ", "%20"));
            if (uri.getPath() == null || uri.getQuery() != null || uri.getFragment() != null)
                throw new IllegalArgumentException("无效的 file URI");
            text = uri.getPath();
            if (uri.getAuthority() != null && !uri.getAuthority().equalsIgnoreCase("localhost"))
                text = "//" + uri.getAuthority() + text;
            else if (text.matches("/[A-Za-z]:/.*")) text = text.substring(1);
        }
        if (text.isBlank() || text.endsWith("/") || text.endsWith("\\"))
            throw new IllegalArgumentException("缺少文件名");
        Path path = Path.of(text);
        if (path.getFileName() == null || Set.of(".", "..").contains(path.getFileName().toString()))
            throw new IllegalArgumentException("缺少文件名");
        return path.normalize();
    }

    private static Path localFile(String raw) {
        Path path = parse(raw);
        if (!path.isAbsolute()) throw new IllegalArgumentException("曲库路径必须是绝对路径");
        return path;
    }

    static String suggestRoot(List<String> paths) {
        Path root = null;
        for (String raw : paths) {
            Path file;
            try {
                file = localFile(raw);
            } catch (IllegalArgumentException e) {
                return "";
            }
            if (root == null) root = file.getParent();
            while (root != null && !file.getParent().startsWith(root)) root = root.getParent();
            if (root == null) return "";
        }
        return root == null ? "" : root.toString();
    }

    /** 两个目录均为空时保留本机路径。手机路径使用正斜杠，行间仅一个 LF。 */
    static String export(List<String> paths, String windowsRoot, String androidRoot) {
        if (paths.isEmpty()) throw new IllegalArgumentException("歌单中没有可导出的歌曲");
        Path source = null;
        String target = androidRoot.strip();
        if (!windowsRoot.isBlank() || !target.isEmpty()) {
            source = Path.of(windowsRoot.strip()).normalize();
            if (!source.isAbsolute()) throw new IllegalArgumentException("请输入电脑音乐目录的绝对路径");
            if (!target.startsWith("/") || target.contains("//") || target.contains("\\")
                    || target.chars().anyMatch(Character::isISOControl)
                    || Arrays.stream(target.split("/")).anyMatch(s -> s.equals(".") || s.equals("..")))
                throw new IllegalArgumentException("请输入手机音乐目录的绝对路径，例如 /storage/emulated/0/Music");
            if (!target.endsWith("/")) target += "/";
        }
        StringJoiner output = new StringJoiner("\n");
        Set<Path> seen = new HashSet<>();
        for (String raw : paths) {
            Path file = localFile(raw);
            if (!seen.add(key(file))) throw new IllegalArgumentException("多首曲目使用同一路径，TXT 无法区分：" + file);
            if (source == null) {
                output.add(file.toString());
            } else {
                if (!file.startsWith(source) || file.equals(source))
                    throw new IllegalArgumentException("曲目不在所选电脑音乐目录下：" + file);
                output.add(target + source.relativize(file).toString().replace('\\', '/'));
            }
        }
        return output.toString();
    }
}
