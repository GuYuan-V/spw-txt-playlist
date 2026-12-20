package salt.txt;

import com.xuncorp.spw.workshop.api.PlaybackExtensionPoint.MediaItem;
import com.xuncorp.spw.workshop.api.WorkshopApi;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** 通过 Workshop 的实际曲目类型验证 TXT 和直接粘贴能命中同一批歌曲，不打开真实数据库。 */
public final class AutoMatchTest {
    private static int checks;

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    private static <T> T stub(Class<T> type, Map<String,Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(o,m,args)->{
            if (!values.containsKey(m.getName())) throw new AssertionError("不应调用 " + m.getName());
            return values.get(m.getName());
        }));
    }
    private static MediaItem item(String id, String title, String artist) {
        return new MediaItem(title,artist,"","","D:/collection/"+id+".flac",id,0,"",0,0,false,true);
    }

    public static void main(String[] args) throws Exception {
        var tracks = List.of(item("001","潮汐","北岸"),item("002","潮汐","星空"),
                item("003","晚风","光年"),item("004","晚风 (Live)","光年"),
                item("005","晴天?","AC/DC"),item("006","101","北岸"));
        var manager = stub(WorkshopApi.Manager.class,Map.of("isPermissionGranted",true));
        var library = stub(WorkshopApi.Library.class,Map.of("getAllTracks",CompletableFuture.completedFuture(tracks)));
        WorkshopApi.Companion.setInstance(stub(WorkshopApi.class,Map.of("getManager",manager,"getLibrary",library)));
        String text = "\uFEFF01 - 北岸 - 潮汐\r\n潮汐\n晚风\n晚风（Live）\nAC/DC - 晴天?\n"
                + "星空\t潮汐\n晚风 - 光年\n/storage/emulated/0/音乐/晚风.mp3\n没有收录\n101\n";
        var transfer = new Transfer(() -> true);
        var pasted = transfer.previewText(text,null);
        var result = pasted.result();
        eq(List.of("001","003","004","005","002","006"),result.ids());
        eq(2,result.duplicates());
        eq(List.of(2,9),result.issues().stream().map(PlaylistText.Issue::line).toList());
        eq("D:/collection/001.flac",pasted.paths().getFirst());
        eq("01 - 北岸 - 潮汐",result.named().get("001"));
        eq("文本",result.encoding());
        var file = Files.writeString(Files.createTempFile("playlist-names-",".txt"),text);
        var fromFile = transfer.preview(file,null);
        eq(result.ids(),fromFile.result().ids());
        eq(result.named(),fromFile.result().named());
        eq(result.issues(),fromFile.result().issues());
        eq(pasted.paths(),fromFile.paths());
        var filtered = Transfer.filter(result,Map.of("002","2","004","4","005","5","006","6"),Set.of("001","003"));
        eq(List.of("004","005","002","006"),filtered.result().ids());
        eq(2,filtered.existing());
        for (String bad : List.of("  \n ","\u0000","\n".repeat(200_000)+"末行")) {
            try { transfer.previewText(bad,null); throw new AssertionError("输入应被拒绝"); }
            catch (IOException ok) { checks++; }
        }
        System.out.println("AutoMatchTest OK (" + checks + " checks)");
    }
}
