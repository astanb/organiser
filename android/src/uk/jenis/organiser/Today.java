package uk.jenis.organiser;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class Today extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xff213e35);
        getWindow().setNavigationBarColor(0xff213e35);
        WebView view = new WebView(this);
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setDomStorageEnabled(true);
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView web, WebResourceRequest request) {
                Uri url = request.getUrl();
                if ("https://www.icloud.com/calendar/".equals(url.toString())) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(Today.this, "Install a browser to open iCloud Calendar", Toast.LENGTH_LONG).show();
                    }
                }
                return true;
            }
        });
        setContentView(view);
        view.loadUrl("file:///android_asset/today.html");
    }
}
