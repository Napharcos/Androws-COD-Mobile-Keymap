#define COBJMACROS
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <objbase.h>
#include <string.h>
#include <stdlib.h>
#include "WebView2.h"
#include "loader_blob.inc"
#define loader_dll WebView2Loader_dll
#define loader_dll_len WebView2Loader_dll_len

static HWND g_hwnd = NULL;
static ICoreWebView2Controller *g_controller = NULL;
static ICoreWebView2 *g_webview = NULL;
static wchar_t *g_html = NULL;
static RECT g_bounds = {0, 0, 0, 0};

typedef HRESULT (STDAPICALLTYPE *CreateEnvFn)(
    PCWSTR browserFolder, PCWSTR userDataFolder,
    ICoreWebView2EnvironmentOptions *options,
    ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *handler);

#define IMPL_IUNKNOWN(NAME, TYPE)                                              \
    static HRESULT STDMETHODCALLTYPE NAME##_QI(TYPE *This, REFIID r, void **p) \
        { *p = This; return S_OK; }                                            \
    static ULONG STDMETHODCALLTYPE NAME##_AddRef(TYPE *This) { return 2; }     \
    static ULONG STDMETHODCALLTYPE NAME##_Release(TYPE *This) { return 1; }

/* ---- Controller kész ---- */
IMPL_IUNKNOWN(Ctrl, ICoreWebView2CreateCoreWebView2ControllerCompletedHandler)

static HRESULT STDMETHODCALLTYPE Ctrl_Invoke(
    ICoreWebView2CreateCoreWebView2ControllerCompletedHandler *This,
    HRESULT hr, ICoreWebView2Controller *ctrl)
{
    if (FAILED(hr) || !ctrl) return hr;
    g_controller = ctrl;
    ICoreWebView2Controller_AddRef(ctrl);
    ICoreWebView2Controller_get_CoreWebView2(ctrl, &g_webview);
    ICoreWebView2Controller_put_Bounds(ctrl, g_bounds);
    ICoreWebView2Controller_put_IsVisible(ctrl, TRUE);
    if (g_webview && g_html)
        ICoreWebView2_NavigateToString(g_webview, g_html);
    return S_OK;
}

static ICoreWebView2CreateCoreWebView2ControllerCompletedHandlerVtbl g_ctrlVtbl = {
    Ctrl_QI, Ctrl_AddRef, Ctrl_Release, Ctrl_Invoke
};
static ICoreWebView2CreateCoreWebView2ControllerCompletedHandler g_ctrlHandler = { &g_ctrlVtbl };

/* ---- Environment kész ---- */
IMPL_IUNKNOWN(Env, ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler)

static HRESULT STDMETHODCALLTYPE Env_Invoke(
    ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler *This,
    HRESULT hr, ICoreWebView2Environment *env)
{
    if (FAILED(hr) || !env) return hr;
    return ICoreWebView2Environment_CreateCoreWebView2Controller(env, g_hwnd, &g_ctrlHandler);
}

static ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandlerVtbl g_envVtbl = {
    Env_QI, Env_AddRef, Env_Release, Env_Invoke
};
static ICoreWebView2CreateCoreWebView2EnvironmentCompletedHandler g_envHandler = { &g_envVtbl };

/* ---- Beágyazott loader DLL kiírása és betöltése ---- */
static HMODULE load_embedded_loader(const wchar_t *baseDir)
{
    wchar_t path[MAX_PATH];
    wcscpy(path, baseDir);
    CreateDirectoryW(path, NULL);
    wcscat(path, L"\\WebView2Loader.dll");

    WIN32_FILE_ATTRIBUTE_DATA fad;
    int needWrite = 1;
    if (GetFileAttributesExW(path, GetFileExInfoStandard, &fad) &&
        fad.nFileSizeHigh == 0 && fad.nFileSizeLow == loader_dll_len)
        needWrite = 0;   // már kiírtuk korábban (vagy egy másik példány használja)

    if (needWrite) {
        HANDLE f = CreateFileW(path, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS,
                               FILE_ATTRIBUTE_NORMAL, NULL);
        if (f == INVALID_HANDLE_VALUE) return NULL;
        DWORD wr = 0;
        BOOL ok = WriteFile(f, loader_dll, loader_dll_len, &wr, NULL);
        CloseHandle(f);
        if (!ok || wr != loader_dll_len) return NULL;
    }
    return LoadLibraryW(path);
}

/* ---- Publikus API ---- */
int kofi_wv_init(void *hwnd, const char *html, int x, int y, int w, int h)
{
    g_hwnd = (HWND)hwnd;
    g_bounds.left = x; g_bounds.top = y;
    g_bounds.right = x + w; g_bounds.bottom = y + h;

    int n = MultiByteToWideChar(CP_UTF8, 0, html, -1, NULL, 0);
    g_html = (wchar_t *)malloc(n * sizeof(wchar_t));
    MultiByteToWideChar(CP_UTF8, 0, html, -1, g_html, n);

    CoInitializeEx(NULL, COINIT_APARTMENTTHREADED);

    wchar_t base[MAX_PATH];
    DWORD len = GetEnvironmentVariableW(L"LOCALAPPDATA", base, MAX_PATH);
    if (len == 0 || len >= MAX_PATH - 40) return -1;
    wcscat(base, L"\\KofiDialogDemo");

    HMODULE m = load_embedded_loader(base);
    if (!m) return -2;
    CreateEnvFn fn = (CreateEnvFn)GetProcAddress(m, "CreateCoreWebView2EnvironmentWithOptions");
    if (!fn) return -3;

    wchar_t userData[MAX_PATH];
    wcscpy(userData, base);
    wcscat(userData, L"\\WebView2");

    HRESULT hr = fn(NULL, userData, NULL, &g_envHandler);
    return SUCCEEDED(hr) ? 0 : -4;
}

void kofi_wv_resize(int x, int y, int w, int h)
{
    g_bounds.left = x; g_bounds.top = y;
    g_bounds.right = x + w; g_bounds.bottom = y + h;
    if (g_controller) ICoreWebView2Controller_put_Bounds(g_controller, g_bounds);
}

void kofi_wv_destroy(void)
{
    if (g_controller) {
        ICoreWebView2Controller_Close(g_controller);
        ICoreWebView2Controller_Release(g_controller);
        g_controller = NULL;
    }
    if (g_webview) { ICoreWebView2_Release(g_webview); g_webview = NULL; }
    if (g_html) { free(g_html); g_html = NULL; }
}