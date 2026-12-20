package salt.txt;

import androidx.compose.ui.\u0750;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.intrinsics.IntrinsicsKt;

import java.awt.EventQueue;
import java.awt.Window;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** 加载宿主 FileKit，替换实际弹窗调用，验证参数和协程返回值。 */
public final class NativePickerTest {
    private static int checks;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("NativePicker #" + (checks + 1));
        checks++;
    }

    private static \u0750 mock(String saveName, File selected) {
        return (\u0750) Proxy.newProxyInstance(\u0750.class.getClassLoader(), new Class<?>[]{\u0750.class},
                (proxy, method, args) -> {
                    boolean save = saveName != null;
                    check(method.getName().equals(save ? "openFileSaver" : "openFilePicker"));
                    if (save) {
                        check(saveName.equals(args[0]));
                        check("txt".equals(args[1]));
                    }
                    int start = save ? 2 : 0;
                    check(Set.of("txt").equals(args[start]));
                    check(args[start + 1] == null);
                    check(args[start + 2].getClass().getName().equals("androidx.compose.ui.\u0cb2"));
                    if (!save) return selected;
                    Continuation<?> continuation = (Continuation<?>) args[start + 3];
                    Thread.startVirtualThread(() -> continuation.resumeWith(selected));
                    return IntrinsicsKt.getCOROUTINE_SUSPENDED();
                });
    }

    public static void main(String[] args) throws Exception {
        var actual = NativePicker.platformPicker();
        check(actual.getClass().getName().equals("androidx.compose.ui.\u0229"));
        check(actual == NativePicker.platformPicker());
        check(Class.forName("androidx.compose.ui.\u01b2$\u0528").getMethod("\u037f", Window.class)
                .getReturnType().getName().equals("androidx.compose.ui.\u01b2"));
        var selected = new File("模拟 歌单.TXT");
        check(NativePicker.request(mock(null, selected), null, null) == selected);
        check(NativePicker.request(mock(null, null), null, null) == null);
        check(NativePicker.request(mock("导出.txt", selected), null, "导出.txt") == selected);
        check(NativePicker.request(mock("导出.txt", null), null, "导出.txt") == null);
        try {
            NativePicker.request(mock(null, new File("其他.spmod")), null, null);
            throw new AssertionError("不应接受其他后缀");
        } catch (IllegalArgumentException expected) { checks++; }
        try {
            NativePicker.request(null, null, "导出.zip");
            throw new AssertionError("不应建议其他后缀");
        } catch (IllegalArgumentException expected) { checks++; }
        var blocked = new AtomicBoolean();
        EventQueue.invokeAndWait(() -> {
            try {
                NativePicker.choose(null, "invalid");
            } catch (IllegalStateException expected) {
                blocked.set(true);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        check(blocked.get());
        System.out.println("NativePickerTest OK (" + checks + " checks)");
    }
}
