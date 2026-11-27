package com.tripsync.ui;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.jna.Callback;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;

import javafx.stage.Stage;

/**
 * Windows 창 제목줄을 앱에 맞춘다 (JNA 로 Windows API 를 부른다).
 *
 * 1) follow(): 기본 제목줄의 색을 앱 테마(밝음 / 어두움)에 맞춘다. 대화상자에 쓴다.
 * 2) customize(): 기본 제목줄을 없애고 앱이 그린 TitleBar 를 제목줄로 쓴다. 창의 테두리는 Windows 것을
 *    그대로 두므로 그림자 · 가장자리로 크기 조절 · 끌어서 옮기기 · 더블클릭 최대화 · 화면 가장자리에
 *    붙이기(Snap)는 Windows 가 처리한다. 방법:
 *    - WM_NCCALCSIZE: 제목줄 높이만큼을 앱 화면(클라이언트 영역)에 돌려준다.
 *    - WM_NCHITTEST : 앱 화면 위쪽에서 TitleBar 의 빈 곳은 "제목줄", 맨 위 몇 픽셀은 "위쪽 테두리" 라고 답한다.
 *
 * Windows 가 아니거나 무엇이든 실패하면 기본 제목줄을 그대로 쓴다 (customize 가 false 를 돌려준다).
 */
public final class WindowChrome {

    // ---- Windows 상수 ----
    private static final int GWLP_WNDPROC = -4;
    private static final int WM_NCCALCSIZE = 0x0083;
    private static final int WM_NCHITTEST = 0x0084;
    private static final int HTCLIENT = 1;
    private static final int HTCAPTION = 2;
    private static final int HTTOP = 12;
    private static final int HTTOPLEFT = 13;
    private static final int HTTOPRIGHT = 14;
    private static final int SM_CYSIZEFRAME = 33;
    private static final int SM_CXPADDEDBORDER = 92;
    private static final int SWP_FRAME = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020;   // NOSIZE|NOMOVE|NOZORDER|NOACTIVATE|FRAMECHANGED

    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE_OLD = 19;   // Windows 10 1809 ~ 1909
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;

    // 앱 상단바 색 (app.css / dark.css 의 -ts-surface, -ts-ink)
    private static final int LIGHT_CAPTION = rgb(0xFF, 0xFF, 0xFF);
    private static final int LIGHT_TEXT = rgb(0x1B, 0x25, 0x38);
    private static final int DARK_CAPTION = rgb(0x15, 0x15, 0x17);   // 다크 테마 -ts-surface
    private static final int DARK_TEXT = rgb(0xED, 0xED, 0xEF);

    /** 위쪽 테두리로 크기를 바꿀 수 있는 두께 (논리 픽셀). */
    private static final double TOP_RESIZE = 5;
    private static final double CORNER = 14;

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase().startsWith("windows");
    /** -Dtripsync.nativeTitleBar=true 로 실행하면 앱 제목줄 대신 Windows 기본 제목줄을 쓴다 (문제가 생겼을 때). */
    private static boolean unavailable = !WINDOWS || Boolean.getBoolean("tripsync.nativeTitleBar");

    private interface Dwm extends Library {
        int DwmSetWindowAttribute(Pointer hwnd, int attribute, IntByReference value, int size);
    }

    /** 창 메시지 처리 함수 (LRESULT CALLBACK WndProc(HWND, UINT, WPARAM, LPARAM), 64비트). */
    public interface WndProc extends Callback {
        long callback(Pointer hwnd, int message, long wParam, long lParam);
    }

    private interface User32 extends Library {
        Pointer FindWindowW(WString className, WString title);

        boolean SetWindowPos(Pointer hwnd, Pointer after, int x, int y, int cx, int cy, int flags);

        Pointer SetWindowLongPtrW(Pointer hwnd, int index, WndProc proc);

        long CallWindowProcW(Pointer previous, Pointer hwnd, int message, long wParam, long lParam);

        boolean IsZoomed(Pointer hwnd);

        int GetDpiForWindow(Pointer hwnd);

        int GetSystemMetricsForDpi(int index, int dpi);

        boolean ScreenToClient(Pointer hwnd, Pointer point);

        boolean GetClientRect(Pointer hwnd, Pointer rect);
    }

    private static Dwm dwm;
    private static User32 user32;

    /** 창마다 바꿔 끼운 메시지 처리 함수. 가비지 컬렉터가 치우지 않도록 붙잡아 둔다. */
    private static final Map<Pointer, WndProc> installed = new ConcurrentHashMap<>();

    private WindowChrome() {
    }

    /**
     * 기본 제목줄을 없애고 bar 를 제목줄로 쓴다. 창이 화면에 나온 뒤 부른다.
     * @return 성공하면 true (bar 를 보여 줄 것), 아니면 false (기본 제목줄을 그대로 쓴다)
     */
    public static boolean customize(Stage stage, TitleBar bar) {
        if (unavailable || !stage.isShowing()) {
            return false;
        }
        try {
            if (Native.POINTER_SIZE != 8) {
                return false;   // 64비트 Java 에서만 (SetWindowLongPtrW)
            }
            Pointer hwnd = handle(stage);
            if (hwnd == null) {
                return false;
            }
            Pointer[] previous = new Pointer[1];
            Memory point = new Memory(8);
            Memory rect = new Memory(16);
            WndProc proc = (window, message, wParam, lParam) -> {
                try {
                    if (message == WM_NCCALCSIZE && wParam != 0) {
                        return removeCaption(previous[0], window, message, wParam, lParam);
                    }
                    if (message == WM_NCHITTEST) {
                        long hit = user32.CallWindowProcW(previous[0], window, message, wParam, lParam);
                        Integer ours = hitTest(stage, bar, window, lParam, point, rect);
                        return ours != null ? ours : hit;
                    }
                } catch (Throwable e) {
                    // 아래 기본 처리로 넘긴다.
                }
                return user32.CallWindowProcW(previous[0], window, message, wParam, lParam);
            };
            previous[0] = user32.SetWindowLongPtrW(hwnd, GWLP_WNDPROC, proc);
            if (previous[0] == null) {
                return false;
            }
            installed.put(hwnd, proc);
            user32.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FRAME);
            follow(stage);
            return true;
        } catch (Throwable e) {
            unavailable = true;
            System.err.println("[알림] 앱 제목줄을 쓰지 못해 기본 제목줄을 씁니다: " + e);
            return false;
        }
    }

    /** 기본 처리로 테두리 두께를 계산하게 한 뒤, 위쪽만 원래 창 위치로 되돌려 제목줄 자리를 앱에 준다. */
    private static long removeCaption(Pointer previous, Pointer hwnd, int message, long wParam, long lParam) {
        Pointer params = new Pointer(lParam);   // NCCALCSIZE_PARAMS.rgrc[0] = {left, top, right, bottom}
        int top = params.getInt(4);
        long result = user32.CallWindowProcW(previous, hwnd, message, wParam, lParam);
        int newTop = top;
        if (user32.IsZoomed(hwnd)) {
            // 최대화하면 창 테두리가 화면 밖으로 나가 있으므로 그만큼 내려야 위가 잘리지 않는다.
            int dpi = user32.GetDpiForWindow(hwnd);
            newTop += user32.GetSystemMetricsForDpi(SM_CYSIZEFRAME, dpi)
                    + user32.GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi);
        }
        params.setInt(4, newTop);
        return result;
    }

    /**
     * 앱 화면 안의 점에 대한 답. 앱 화면 밖(좌우 · 아래 테두리)이면 null 을 돌려 Windows 의 답을 쓴다.
     * 앱 화면 안이면 기본 처리의 답(예전 제목줄 버튼 자리 등)은 무시하고 여기서 정한다.
     */
    private static Integer hitTest(Stage stage, TitleBar bar, Pointer hwnd, long lParam, Memory point, Memory rect) {
        point.setInt(0, (short) (lParam & 0xFFFF));
        point.setInt(4, (short) ((lParam >> 16) & 0xFFFF));
        if (!user32.ScreenToClient(hwnd, point) || !user32.GetClientRect(hwnd, rect)) {
            return null;
        }
        int px = point.getInt(0);
        int py = point.getInt(4);
        int width = rect.getInt(8);
        int height = rect.getInt(12);
        if (px < 0 || py < 0 || px >= width || py >= height) {
            return null;
        }
        double scale = user32.GetDpiForWindow(hwnd) / 96.0;
        double x = px / scale;
        double y = py / scale;
        double sceneWidth = width / scale;

        if (!user32.IsZoomed(hwnd) && y < TOP_RESIZE) {
            if (x < CORNER) {
                return HTTOPLEFT;
            }
            if (x > sceneWidth - CORNER) {
                return HTTOPRIGHT;
            }
            return HTTOP;
        }
        if (bar.isVisible() && y < bar.getHeight() && !bar.isOnButton(x, y)) {
            return HTCAPTION;
        }
        return HTCLIENT;
    }

    // ---- 기본 제목줄 색 (대화상자 등) ----------------------------------------------------

    /** 창이 화면에 나온 뒤 부른다. 테마를 바꾸면 테두리 · 제목줄 색도 따라 바뀐다. */
    public static void follow(Stage stage) {
        if (unavailable || stage.getProperties().containsKey(Theme.class)) {
            return;
        }
        stage.getProperties().put(Theme.class, Boolean.TRUE);
        applyColors(stage);
        Theme.darkProperty().addListener((obs, old, dark) -> applyColors(stage));
        stage.showingProperty().addListener((obs, old, showing) -> {
            if (showing) {
                applyColors(stage);
            }
        });
    }

    private static void applyColors(Stage stage) {
        if (unavailable || !stage.isShowing()) {
            return;
        }
        try {
            Pointer hwnd = handle(stage);
            if (hwnd == null) {
                return;
            }
            boolean dark = Theme.isDark();
            set(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, dark ? 1 : 0, DWMWA_USE_IMMERSIVE_DARK_MODE_OLD);
            set(hwnd, DWMWA_CAPTION_COLOR, dark ? DARK_CAPTION : LIGHT_CAPTION, -1);
            set(hwnd, DWMWA_TEXT_COLOR, dark ? DARK_TEXT : LIGHT_TEXT, -1);
            // 다크 모드 전환은 테두리를 다시 그려야 바로 보인다.
            user32.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FRAME);
        } catch (Throwable e) {
            unavailable = true;
            System.err.println("[알림] 창 제목줄 색을 바꾸지 못했습니다: " + e);
        }
    }

    private static void set(Pointer hwnd, int attribute, int value, int fallbackAttribute) {
        int result = dwm.DwmSetWindowAttribute(hwnd, attribute, new IntByReference(value), 4);
        if (result != 0 && fallbackAttribute >= 0) {
            dwm.DwmSetWindowAttribute(hwnd, fallbackAttribute, new IntByReference(value), 4);
        }
    }

    /**
     * 이 창의 Windows 핸들. 같은 제목의 창이 둘(앱을 두 번 띄움)일 수 있으므로 잠깐 고유한 제목으로
     * 바꿔서 찾고 되돌린다. 한 번 찾으면 창에 기억해 둔다.
     */
    private static Pointer handle(Stage stage) {
        Object cached = stage.getProperties().get(WindowChrome.class);
        if (cached instanceof Pointer pointer) {
            return pointer;
        }
        if (dwm == null) {
            dwm = Native.load("dwmapi", Dwm.class);
            user32 = Native.load("user32", User32.class);
        }
        String title = stage.getTitle();
        String marker = "tripsync-" + UUID.randomUUID();
        stage.setTitle(marker);
        try {
            Pointer hwnd = user32.FindWindowW(null, new WString(marker));
            if (hwnd != null) {
                stage.getProperties().put(WindowChrome.class, hwnd);
            }
            return hwnd;
        } finally {
            stage.setTitle(title);
        }
    }

    /** Windows COLORREF (0x00BBGGRR). */
    private static int rgb(int r, int g, int b) {
        return r | (g << 8) | (b << 16);
    }
}
