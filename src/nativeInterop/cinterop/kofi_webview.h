#ifndef KOFI_WEBVIEW_H
#define KOFI_WEBVIEW_H

#ifdef __cplusplus
extern "C" {
#endif

int  kofi_wv_init(void* hwnd, const char* html_utf8, int x, int y, int w, int h);
void kofi_wv_resize(int x, int y, int w, int h);
void kofi_wv_destroy(void);

#ifdef __cplusplus
}
#endif

#endif