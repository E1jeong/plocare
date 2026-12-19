package com.senplo.plocare.address

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** The page needs an https origin of its own; nothing is loaded from it. */
private const val PAGE_ORIGIN = "https://localhost/"

private const val POSTCODE_PAGE = """<!DOCTYPE html>
<html lang="ko">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{margin:0}#search{position:fixed;inset:0}</style>
</head>
<body>
<div id="search"></div>
<script src="https://t1.kakaocdn.net/mapjsapi/bundle/postcode/prod/postcode.v2.js" onerror="PloCare.onFailed()"></script>
<script>
if (window.daum && daum.Postcode) {
  new daum.Postcode({
    width: '100%',
    height: '100%',
    oncomplete: function (data) {
      var address = data.userSelectedType === 'J' ? data.jibunAddress : data.roadAddress;
      address = address || data.address;
      PloCare.onSelected(data.buildingName ? address + ' ' + data.buildingName : address, data.zonecode || '');
    }
  }).embed(document.getElementById('search'));
}
</script>
</body>
</html>"""

private class AddressBridge(
    private val post: (() -> Unit) -> Unit,
    private val selected: (String, String) -> Unit,
    private val failed: () -> Unit,
) {
    // Called on the WebView's own thread.
    @JavascriptInterface
    fun onSelected(address: String, postcode: String) = post { if (address.isNotBlank()) selected(address, postcode) }

    @JavascriptInterface
    fun onFailed() = post { failed() }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
actual fun AddressSearchView(
    modifier: Modifier,
    onSelected: (address: String, postcode: String) -> Unit,
    fallback: @Composable () -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    val currentOnSelected by rememberUpdatedState(onSelected)
    if (failed) {
        Box(modifier) { fallback() }
        return
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                // With wrap-content the page's own height resolves to zero and nothing shows.
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                addJavascriptInterface(
                    AddressBridge(post = { post(it) }, selected = { address, postcode -> currentOnSelected(address, postcode) }, failed = { failed = true }),
                    "PloCare",
                )
                loadDataWithBaseURL(PAGE_ORIGIN, POSTCODE_PAGE, "text/html", "utf-8", null)
            }
        },
        onRelease = WebView::destroy,
    )
}
