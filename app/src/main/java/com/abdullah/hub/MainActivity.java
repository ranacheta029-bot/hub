package com.abdullah.hub;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.fingerprint.FingerprintManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;

public class MainActivity extends Activity {
    private static final int PICK_FILE = 41;
    private static final int ASK_PERMS = 42;
    private static final String FP_KEY = "hub_fp_key";
    private static final String FP_PREFS = "hub_fp";

    interface FpCallback {
        void ok(Cipher c);
        void fail(String msg);
    }

    private WebView web;
    private WebView printer;
    private ValueCallback<Uri[]> pendingFile;
    private boolean backOnce = false;
    static final int SAVE_DOC = 43;
    static final int BT_PERM = 44;
    private String pendingDoc = "";

    /** Bluetooth on Android 12 and newer needs BLUETOOTH_CONNECT at run time. */
    boolean btReady() {
        if (Build.VERSION.SDK_INT < 31) return true;
        if (checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
        runOnUiThread(new Runnable() {
            public void run() { requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, BT_PERM); }
        });
        return false;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(0xFFF5F5F7);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Api(), "Android");
        web.addJavascriptInterface(new Plus(), "AndroidPlus");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("mailto:")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_SENDTO, Uri.parse(url)));
                    } catch (Exception e) {
                        toast("No email app found on this phone.");
                    }
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                String host = req.getUrl() == null ? null : req.getUrl().getHost();
                if ("appassets.androidplatform.net".equals(host)) return null;
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                r.grant(r.getResources());
            }

            @Override
            public boolean onJsAlert(WebView v, String url, String message, final JsResult res) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message)
                        .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { res.confirm(); }
                        })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            public void onCancel(DialogInterface d) { res.cancel(); }
                        })
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView v, String url, String message, final JsResult res) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message)
                        .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { res.confirm(); }
                        })
                        .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { res.cancel(); }
                        })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            public void onCancel(DialogInterface d) { res.cancel(); }
                        })
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pendingFile != null) pendingFile.onReceiveValue(null);
                pendingFile = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Choose file"), PICK_FILE);
                } catch (Exception e) {
                    pendingFile.onReceiveValue(null);
                    pendingFile = null;
                    return false;
                }
                return true;
            }
        });
        setContentView(web);
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{Manifest.permission.CAMERA}, ASK_PERMS);
        web.loadDataWithBaseURL("https://appassets.androidplatform.net/", readAsset("index.html"), "text/html", "UTF-8", null);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK_FILE && pendingFile != null) {
            Uri[] out = (res == RESULT_OK && data != null && data.getData() != null) ? new Uri[]{data.getData()} : null;
            pendingFile.onReceiveValue(out);
            pendingFile = null;
        }
        if (req == SAVE_DOC && res == RESULT_OK && data != null && data.getData() != null) {
            try {
                OutputStream os = getContentResolver().openOutputStream(data.getData());
                os.write(pendingDoc.getBytes("UTF-8"));
                os.close();
                toast("Saved.");
            } catch (Exception e) {
                toast("Could not save: " + e.getMessage());
            }
        }
    }

    /** Back button: the web app closes panels and goes to Home first; the second press at Home exits. */
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(typeof androidBack==='function'&&androidBack())?'1':'0'", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String handled) {
                if (handled != null && handled.contains("1")) return;
                if (backOnce) { finish(); return; }
                backOnce = true;
                toast("Press back again to exit");
                web.postDelayed(new Runnable() {
                    public void run() { backOnce = false; }
                }, 2000);
            }
        });
    }

    void toast(final String m) {
        runOnUiThread(new Runnable() {
            public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); }
        });
    }

    /** Runs a JavaScript call in the web page (always on the UI thread). */
    void js(final String code) {
        runOnUiThread(new Runnable() {
            public void run() { web.evaluateJavascript(code, null); }
        });
    }

    static byte[] text(String s) {
        return String.valueOf(s).getBytes(StandardCharsets.UTF_8);
    }

    String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            in.close();
            return o.toString("UTF-8");
        } catch (IOException e) {
            return "";
        }
    }

    /** Opens Android's own "Save as" screen: works on every Android version, no storage permission needed. */
    void saveText(final String name, String content) {
        pendingDoc = content;
        runOnUiThread(new Runnable() {
            public void run() {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/octet-stream");
                i.putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, SAVE_DOC);
                } catch (Exception e) {
                    toast("No file app found on this phone.");
                }
            }
        });
    }

    // ---------- fingerprint helpers (Android Keystore key that needs a fingerprint to be used) ----------

    SecretKey fpKey(boolean create) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(FP_KEY)) return (SecretKey) ks.getKey(FP_KEY, null);
        if (!create) return null;
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(FP_KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_CBC)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_PKCS7)
                .setUserAuthenticationRequired(true)
                .build());
        return kg.generateKey();
    }

    void fpAuth(final Cipher cipher, final FpCallback cb) {
        FingerprintManager fm = (FingerprintManager) getSystemService(FINGERPRINT_SERVICE);
        if (fm == null) { cb.fail("No fingerprint sensor on this phone"); return; }
        fm.authenticate(new FingerprintManager.CryptoObject(cipher), new CancellationSignal(), 0,
                new FingerprintManager.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(FingerprintManager.AuthenticationResult r) {
                        cb.ok(r.getCryptoObject().getCipher());
                    }

                    @Override
                    public void onAuthenticationError(int code, CharSequence msg) {
                        cb.fail(String.valueOf(msg));
                    }
                }, null);
    }

    // ---------- bridge 1: window.Android (print, share, save photo) ----------

    public class Api {
        @JavascriptInterface
        public void print(final String html, final String name) {
            runOnUiThread(new Runnable() {
                public void run() {
                    printer = new WebView(MainActivity.this);
                    printer.setWebViewClient(new WebViewClient() {
                        @Override
                        public void onPageFinished(WebView v, String url) {
                            PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                            if (pm != null) pm.print(name, v.createPrintDocumentAdapter(name), new PrintAttributes.Builder().build());
                        }
                    });
                    printer.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                }
            });
        }

        @JavascriptInterface
        public void share(final String name, final String content) {
            saveText(name, content);
        }

        @JavascriptInterface
        public void saveImage(final String name, final String dataUrl) {
            try {
                byte[] bytes = Base64.decode(dataUrl.substring(dataUrl.indexOf(',') + 1), Base64.DEFAULT);
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, name.replaceAll("[^A-Za-z0-9._-]", "_"));
                FileOutputStream o = new FileOutputStream(f);
                o.write(bytes);
                o.close();
                toast("Owner access photo saved: " + f.getName());
            } catch (Exception e) {
                toast("Photo not saved: " + e.getMessage());
            }
        }
    }

    // ---------- bridge 2: window.AndroidPlus (internet allowlist, printers, fingerprint, assets) ----------
    // Results come back to the page through netDone / printDone / fpDone / fpUnlockDone(id, ok, hex).

    public class Plus {
        @JavascriptInterface
        public void http(final String id, final String method, final String url, final String headers, final String bodyHex) {
            new Thread(new Runnable() {
                public void run() {
                    try {
                        Net.Resp r = Net.request(method, url, headers, Net.fromHex(bodyHex));
                        js("netDone('" + id + "'," + r.status + ",'" + r.hex + "')");
                    } catch (Exception e) {
                        js("netDone('" + id + "',0,'" + Net.toHex(text(e.getMessage())) + "')");
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public void printWifi(final String id, final String ip, final String port, final String hexBytes) {
            new Thread(new Runnable() {
                public void run() {
                    try {
                        Net.printWifi(ip, Integer.parseInt(port), Net.fromHex(hexBytes));
                        js("printDone('" + id + "',1,'')");
                    } catch (Exception e) {
                        js("printDone('" + id + "',0,'" + Net.toHex(text(e.getMessage())) + "')");
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public String btList() {
            if (!btReady()) return "";
            StringBuilder sb = new StringBuilder();
            try {
                BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                if (a == null) return "";
                for (BluetoothDevice d : a.getBondedDevices()) {
                    String name = String.valueOf(d.getName()).replaceAll("[|;]", " ");
                    sb.append(name).append('|').append(d.getAddress()).append(';');
                }
            } catch (Exception e) {
                // no Bluetooth permission or no adapter: return an empty list
            }
            return sb.toString();
        }

        @JavascriptInterface
        public void btPrint(final String id, final String mac, final String hexBytes) {
            new Thread(new Runnable() {
                public void run() {
                    if (!btReady()) { js("printDone('" + id + "',0,'" + Net.toHex(text("Allow Bluetooth permission, then press Test print again")) + "')"); return; }
                    BluetoothSocket sock = null;
                    try {
                        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
                        a.cancelDiscovery();
                        BluetoothDevice d = a.getRemoteDevice(mac);
                        sock = d.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"));
                        sock.connect();
                        OutputStream os = sock.getOutputStream();
                        os.write(Net.fromHex(hexBytes));
                        os.flush();
                        Thread.sleep(1000);
                        js("printDone('" + id + "',1,'')");
                    } catch (Exception e) {
                        js("printDone('" + id + "',0,'" + Net.toHex(text(e.getMessage())) + "')");
                    } finally {
                        try {
                            if (sock != null) sock.close();
                        } catch (IOException ignored) {
                            // nothing else to do
                        }
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public String fpAvailable() {
            if (Build.VERSION.SDK_INT < 23) return "0";
            try {
                FingerprintManager fm = (FingerprintManager) getSystemService(FINGERPRINT_SERVICE);
                return (fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints()) ? "1" : "0";
            } catch (Exception e) {
                return "0";
            }
        }

        /** Stores the password encrypted with a key that only a fingerprint can use. */
        @JavascriptInterface
        public void fpEnroll(final String id, final String password) {
            runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        if (Build.VERSION.SDK_INT < 23) throw new IllegalStateException("Fingerprint needs Android 6.0 or newer");
                        SecretKey key = fpKey(true);
                        Cipher c = Cipher.getInstance("AES/CBC/PKCS7Padding");
                        c.init(Cipher.ENCRYPT_MODE, key);
                        fpAuth(c, new FpCallback() {
                            public void ok(Cipher ci) {
                                try {
                                    byte[] ct = ci.doFinal(password.getBytes(StandardCharsets.UTF_8));
                                    getSharedPreferences(FP_PREFS, MODE_PRIVATE).edit()
                                            .putString("iv", Net.toHex(ci.getIV()))
                                            .putString("ct", Net.toHex(ct)).apply();
                                    js("fpDone('" + id + "',1,'" + Net.toHex(text("Fingerprint enabled")) + "')");
                                } catch (Exception e) {
                                    js("fpDone('" + id + "',0,'" + Net.toHex(text(e.toString())) + "')");
                                }
                            }

                            public void fail(String m) {
                                js("fpDone('" + id + "',0,'" + Net.toHex(text(m)) + "')");
                            }
                        });
                    } catch (Exception e) {
                        js("fpDone('" + id + "',0,'" + Net.toHex(text("Fingerprint: " + e)) + "')");
                    }
                }
            });
        }

        @JavascriptInterface
        public void fpUnlock(final String id) {
            runOnUiThread(new Runnable() {
                public void run() {
                    try {
                        if (Build.VERSION.SDK_INT < 23) throw new IllegalStateException("Fingerprint needs Android 6.0 or newer");
                        final SharedPreferences sp = getSharedPreferences(FP_PREFS, MODE_PRIVATE);
                        String ivHex = sp.getString("iv", null);
                        SecretKey key = fpKey(false);
                        if (key == null || ivHex == null) {
                            js("fpUnlockDone('" + id + "',0,'" + Net.toHex(text("Fingerprint is not set up")) + "')");
                            return;
                        }
                        Cipher c = Cipher.getInstance("AES/CBC/PKCS7Padding");
                        c.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(Net.fromHex(ivHex)));
                        fpAuth(c, new FpCallback() {
                            public void ok(Cipher ci) {
                                try {
                                    byte[] pw = ci.doFinal(Net.fromHex(sp.getString("ct", "")));
                                    js("fpUnlockDone('" + id + "',1,'" + Net.toHex(pw) + "')");
                                } catch (Exception e) {
                                    js("fpUnlockDone('" + id + "',0,'" + Net.toHex(text(e.toString())) + "')");
                                }
                            }

                            public void fail(String m) {
                                js("fpUnlockDone('" + id + "',0,'" + Net.toHex(text(m)) + "')");
                            }
                        });
                    } catch (Exception e) {
                        js("fpUnlockDone('" + id + "',0,'" + Net.toHex(text("Fingerprint: " + e)) + "')");
                    }
                }
            });
        }

        /** Only the Apps Script file can be read this way. */
        @JavascriptInterface
        public String getAsset(String name) {
            if (!"script.gs".equals(name)) return "";
            return readAsset(name);
        }

        @JavascriptInterface
        public void copyText(final String t) {
            runOnUiThread(new Runnable() {
                public void run() {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("text", t));
                    toast("Copied. Ab Google Apps Script mein paste karein.");
                }
            });
        }
    }
}
