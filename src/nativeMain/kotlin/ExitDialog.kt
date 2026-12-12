@file:OptIn(ExperimentalForeignApi::class)

import kotlinx.cinterop.*
import platform.windows.*
import kofi.*
import platform.windows.GetStockObject

class ExitDialogTexts(
    val title: String,
    val message: String,
    val cancel: String,
    val donate: String,
    val close: String,
    val webError: String
)

private const val URL = "https://ko-fi.com/napharcos"

private const val CANCEL_ID = 5001
private const val DONATE_ID = 5002
private const val CLOSE_ID = 5003
private const val URL_ID = 5004

private const val dlgWidth = 400
private const val dlgHeight = 120
private const val webHeight = 720// + textHeight
private const val donateButtonWidth = buttonWidth + 20

/** true: the upper ✕ close the entire app, false: just the dialog. */
private const val TOP_X_CLOSES_APP = true

private const val KOFI_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8">
<style>html,body{margin:0;overflow-x:hidden;background:#f9f9f9}iframe{box-sizing:border-box}</style>
</head><body>
<iframe id='kofiframe' src='https://ko-fi.com/napharcos/?hidefeed=true&widget=true&embed=true&preview=true' style='border:none;width:100%;padding:4px;background:#f9f9f9;' height='712' title='napharcos'></iframe>
</body></html>"""

private var ownerWnd: HWND? = null
private var dlgWnd: HWND? = null
private var donateBtn: HWND? = null
private var sepWnd: HWND? = null
private var kofiUrl: HWND? = null
private var classRegistered = false
private var texts: ExitDialogTexts? = null

private fun dlgStyle() = WS_POPUP or WS_CAPTION.toUInt() or WS_SYSMENU.toUInt()

private fun create(
    parent: HWND?, cls: String, text: String?, style: UInt,
    x: Int, y: Int, w: Int, h: Int, id: Int = 0
): HWND? {
    val c = CreateWindowExW(
        dwExStyle = 0u,
        lpClassName = cls,
        lpWindowName = text,
        dwStyle = style,
        X = x,
        Y = y,
        nWidth = w,
        nHeight = h,
        hWndParent = parent,
        hMenu = if (id != 0) id.toLong().toCPointer() else null,
        hInstance = GetModuleHandleW(null),
        lpParam = null
    )
    SendMessageW(c, WM_SETFONT.convert(), GetStockObject(DEFAULT_GUI_FONT).toLong().convert(), 1)
    return c
}

/** Resizes and centers the window; returns the actual client height. */
private fun fitDialog(hwnd: HWND?, desiredClientH: Int): Int = memScoped {
    val work = alloc<RECT>()
    SystemParametersInfoW(SPI_GETWORKAREA.convert(), 0u, work.ptr, 0u)

    val rc = alloc<RECT>()
    rc.left = 0; rc.top = 0
    rc.right = dlgWidth
    rc.bottom = desiredClientH
    AdjustWindowRect(rc.ptr, dlgStyle(), 0)
    ShowWindow(sepWnd, SW_SHOW)
    ShowWindow(kofiUrl, SW_SHOW)

    val extraH = (rc.bottom - rc.top) - desiredClientH
    val winW = rc.right - rc.left
    val workW = work.right - work.left
    val workH = work.bottom - work.top
    val clientH = minOf(desiredClientH, workH - extraH)
    val winH = clientH + extraH

    SetWindowPos(
        hwnd, null,
        work.left + (workW - winW) / 2, work.top + (workH - winH) / 2,
        winW, winH, (SWP_NOZORDER or SWP_NOACTIVATE).toUInt()
    )
    clientH
}

private fun cancelDialog() {
    EnableWindow(ownerWnd, 1)
    DestroyWindow(dlgWnd)
    SetForegroundWindow(ownerWnd)
}

private fun closeApp() {
    EnableWindow(ownerWnd, 1)
    DestroyWindow(ownerWnd)       // the owned dialogue also ends with it
}

private fun onDonate() {
    val hwnd = dlgWnd ?: return
    EnableWindow(donateBtn, 0)

    val clientH = fitDialog(hwnd, dlgHeight + webHeight)
    val rc = kofi_wv_init(hwnd, KOFI_HTML, 0, dlgHeight, dlgWidth, clientH - dlgHeight)

    if (rc != 0) {
        MessageBoxW(
            hwnd,
            "${texts?.webError ?: ""} ($rc)",
            texts?.title,
            (MB_OK or MB_ICONERROR).toUInt()
        )
    }
}

private val dialogProc = staticCFunction { hwnd: HWND?, msg: UINT, wParam: WPARAM, lParam: LPARAM ->
    when (msg) {
        WM_SETCURSOR.toUInt() -> {
            if (wParam.toLong() == kofiUrl.toLong()) {
                val cursor = LoadCursorW(null, IDC_HAND)
                SetCursor(cursor)
                1L
            } else {
                0L
            }
        }
        WM_COMMAND.toUInt() -> {
            when ((wParam and 0xFFFFuL).toInt()) {
                CANCEL_ID -> cancelDialog()
                DONATE_ID -> onDonate()
                CLOSE_ID -> closeApp()
                URL_ID -> ConsoleManager.openUrl(URL)
            }
            0L
        }
        WM_CTLCOLORSTATIC.toUInt() -> {
            when (lParam) {
                sepWnd.toLong() -> { grayBrush.toLong() }
                kofiUrl.toLong() -> {
                    val hdc = wParam.toLong().toCPointer<HDC__>()
                    SetTextColor(wParam.toLong().toCPointer(), RGB(0, 102, 204).toUInt())
                    SetBkMode(wParam.toLong().toCPointer(), TRANSPARENT)
                    SetBkColor(hdc, RGB(255, 255, 255).toUInt())
                    whiteBrush.toLong()
                }
                else -> {
                    val hdc = wParam.toLong().toCPointer<HDC__>()
                    SetBkColor(hdc, RGB(255, 255, 255).toUInt())
                    whiteBrush.toLong()
                }
            }
        }
        WM_CLOSE.toUInt() -> {            // the upper ✕
            if (TOP_X_CLOSES_APP) closeApp() else cancelDialog()
            0L
        }
        WM_DESTROY.toUInt() -> {
            kofi_wv_destroy()
            dlgWnd = null
            0L
        }
        else -> DefWindowProcW(hwnd, msg, wParam, lParam)
    }
}

private fun registerDialogClass() {
    if (classRegistered) return
    memScoped {
        val wc = alloc<WNDCLASSW>()
        wc.lpfnWndProc = dialogProc
        wc.hInstance = GetModuleHandleW(null)
        wc.hCursor = LoadCursorW(null, 32512L.toCPointer())
        wc.hbrBackground = whiteBrush
        wc.lpszClassName = "KofiExitDialog".wcstr.ptr
        wc.hIcon = icon
        RegisterClassW(wc.ptr)
    }
    classRegistered = true
}

fun showExitDialog(owner: HWND?, t: ExitDialogTexts) {
    if (dlgWnd != null) { SetForegroundWindow(dlgWnd); return }

    ownerWnd = owner
    texts = t
    registerDialogClass()

    val hwnd = CreateWindowExW(
        dwExStyle = 0u,
        lpClassName = "KofiExitDialog",
        lpWindowName = t.title,
        dwStyle = dlgStyle(),
        X = 0,
        Y = 0,
        nWidth = dlgWidth,
        nHeight = dlgHeight,
        hWndParent = owner,
        hMenu = null,
        hInstance = GetModuleHandleW(null),
        lpParam = null
    ) ?: return

    dlgWnd = hwnd

    create(
        hwnd, W_STATIC, t.message,
        WS_CHILD.toUInt() or WS_VISIBLE.toUInt() or SS_CENTER.toUInt(),
        margin, margin, dlgWidth - margin * 2, textHeight * 4
    )

    kofiUrl = create(
        hwnd, W_STATIC, URL,
        WS_CHILD.toUInt() or WS_VISIBLE.toUInt() or SS_CENTER.toUInt() or SS_NOTIFY.toUInt(),
        0, dlgHeight + separatorHeight, dlgWidth, textHeight, URL_ID
    )

    val hFont = CreateFontW(
        (-(textHeight / 1.8)).toInt(), 0, 0, 0,
        FW_NORMAL, 0u, 1u, 0u,
        DEFAULT_CHARSET.toUInt(),
        OUT_DEFAULT_PRECIS.toUInt(),
        CLIP_DEFAULT_PRECIS.toUInt(),
        DEFAULT_QUALITY.toUInt(),
        DEFAULT_PITCH.toUInt() or FF_DONTCARE.toUInt(),
        "Segoe UI"
    )

    SendMessageW(kofiUrl, WM_SETFONT.toUInt(), hFont.toLong().toULong(), 1)

    sepWnd = create(
        hwnd, W_STATIC, null,
        WS_CHILD.toUInt() or WS_VISIBLE.toUInt(),
        0, dlgHeight, dlgWidth, separatorHeight
    )

    val by = dlgHeight - margin - buttonHeight
    val style = WS_CHILD.toUInt() or WS_VISIBLE.toUInt() or WS_TABSTOP.toUInt()

    val closeX = dlgWidth - margin - buttonWidth
    val donateX = closeX - margin - donateButtonWidth
    val cancelX = donateX - margin - buttonWidth

    create(hwnd, W_BUTTON, t.cancel, style, cancelX, by, buttonWidth, buttonHeight, CANCEL_ID)
    donateBtn = create(hwnd, W_BUTTON, t.donate, style, donateX, by, donateButtonWidth, buttonHeight, DONATE_ID)
    create(hwnd, W_BUTTON, t.close, style, closeX, by, buttonWidth, buttonHeight, CLOSE_ID)

    fitDialog(hwnd, dlgHeight)
    EnableWindow(owner, 0)
    ShowWindow(hwnd, SW_SHOW)
    ShowWindow(sepWnd, SW_HIDE)
    ShowWindow(kofiUrl, SW_HIDE)
    UpdateWindow(hwnd)
}