package salt.txt;

import com.moriafly.salt.core.os.OS;
import com.moriafly.salt.ui.platform.windows.Dwmapi;
import com.moriafly.salt.ui.platform.windows.DwmWindowAttribute;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.ptr.IntByReference;
import java.awt.Window;

/** 只在模组创建的窗口上请求与 SPW 相同的 Windows 材质。系统拒绝时保留主题色。 */
final class PlayerBackdrop {
    private PlayerBackdrop() {}
    static void update(Window window, SaltAppearance theme) {
        if (!Plugin.running() || !window.isDisplayable()) return;
        try {
            if (!(OS.Companion.getCurrent() instanceof OS.Windows os) || os.getWindowsBuild()<22000) return;
            HWND target = new HWND(Native.getWindowPointer(window));
            boolean dark = theme.background().getGreen() < theme.ink().getGreen();
            set(target,DwmWindowAttribute.DWMWA_USE_IMMERSIVE_DARK_MODE,dark ? 1 : 0);
            // 自定义无边框圆角弹窗通过 PERPIXEL_TRANSLUCENT + 抗锯齿 RoundRectangle2D 绘制，
            // 不再叠加 DWM 系统背景材质，避免 HiDPI 下圆角边缘出现白线/矩形溢出。
        } catch (RuntimeException | LinkageError e) { Plugin.note("theme: backdrop unavailable"); }
    }
    private static void set(HWND target, DwmWindowAttribute key, int value) {
        var result = Dwmapi.Companion.getINSTANCE().DwmSetWindowAttribute(target,
                key.getValue(),new IntByReference(value),Integer.BYTES);
        if (result.intValue()<0) Plugin.note("theme: backdrop declined");
    }
}
