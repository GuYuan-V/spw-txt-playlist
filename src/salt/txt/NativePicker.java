package salt.txt;

import androidx.compose.ui.\u0750;
import androidx.compose.ui.\u0cb2;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;

import java.awt.EventQueue;
import java.awt.Window;
import java.io.File;
import java.util.Locale;
import java.util.Set;

/** SPW 1.20.0 内置 FileKit。仅请求选择路径，不打开或写入文件。 */
final class NativePicker {
    private static final String UI = "androidx.compose.ui.";
    private static final Set<String> TXT = Set.of("txt");

    private NativePicker() {}

    static File choose(Window owner, String saveName) throws Exception {
        if (EventQueue.isDispatchThread()) throw new IllegalStateException("文件选择器应从后台线程调用");
        return request(platformPicker(), owner, saveName);
    }

    // 复用 FileKit 自己的 Windows COM 调度线程，不为每个窗口新建线程池。
    static \u0750 platformPicker() throws ReflectiveOperationException {
        return (\u0750) Class.forName(UI + "\u0750$\u037f").getMethod("\u037f").invoke(null);
    }

    static File request(\u0750 picker, Window owner, String saveName) throws Exception {
        boolean save = saveName != null;
        if (save && !isTxt(saveName)) throw new IllegalArgumentException("请指定 TXT 文件名");
        var parent = Class.forName(UI + "\u01b2");
        Object handle = owner == null || !owner.isShowing() ? null :
                Class.forName(UI + "\u01b2$\u0528").getMethod("\u037f", Window.class).invoke(null, owner);
        var settings = \u0cb2.class.getConstructor(String.class, parent, Class.forName(UI + "\u0210"), int.class)
                .newInstance(save ? "导出 TXT 歌单" : "选择 TXT 歌单", handle, null, 4);
        File file = BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, continuation) ->
                save ? picker.openFileSaver(saveName, "txt", TXT, null, settings, continuation)
                     : picker.openFilePicker(TXT, null, settings, continuation));
        if (file != null && !isTxt(file.getName())) throw new IllegalArgumentException("请选择 TXT 文件");
        return file;
    }

    private static boolean isTxt(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".txt");
    }
}
