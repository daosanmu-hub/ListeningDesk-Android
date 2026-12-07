package cn.listeningdesk;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.*;
import androidx.media3.common.MediaItem;
import androidx.media3.transformer.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import org.json.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final int PHOTO=10, RULES=11, SAVE=12, CAMERA=13;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService workers=Executors.newFixedThreadPool(2);
    private final Map<String,String> tracks=new LinkedHashMap<>();
    private WebView web;
    private EditText address;
    private TextView status;
    private LinearLayout root, results;
    private ScrollView list;
    private Button showPage, cancel;
    private String discovery, observe, example, current="", userAgent;
    private volatile int generation;
    private final Set<String> requestedLists=new HashSet<>();
    private int imageRequest;
    private boolean needsPlayback, mainPageFailed;
    private boolean visible, scanningPage, polling, foreground;
    private final Runnable manualHint = () -> {
        if(!scanningPage || !tracks.isEmpty() || isDestroyed())return;
        needsPlayback=true;
        show(visible);
        message(visible?"请在网页中播放听力，应用会继续查找音轨。":"暂未发现音轨。点「打开网页播放」，播放后会继续识别。");
    };

    private AudioTransfer transfer;
    private Transformer transformer;
    private File pending;
    private String filename;
    private int job;
    private ScriptHandler hook;
    private int px(int dp){return Math.round(getResources().getDisplayMetrics().density*dp);}
    private void message(String text){status.setText(text);}
    private LinearLayout row(LinearLayout parent){
        LinearLayout r=new LinearLayout(this);parent.addView(r);return r;
    }
    private Button button(LinearLayout parent,String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setOnClickListener(v->action.run());
        parent.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(249,248,252));setContentView(root);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(px(10)+i.getSystemWindowInsetLeft(),px(4)+i.getSystemWindowInsetTop(),
                px(10)+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        TextView title=new TextView(this);title.setText("听力拾音");title.setTextSize(24);root.addView(title);
        LinearLayout tools=row(root);button(tools,"相机扫码",this::camera);button(tools,"相册识码",()->pick(PHOTO,"image/*"));
        button(tools,"更多",this::more);
        LinearLayout input=row(root);address=new EditText(this);address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("网页或音频链接");input.addView(address,new LinearLayout.LayoutParams(0,-2,3));
        button(input,"识别",()->open(address.getText().toString()));
        address.setOnEditorActionListener((v,id,e)->{open(address.getText().toString());return true;});
        status=new TextView(this);root.addView(status);message("点击相机扫码，对准教材上的二维码。");
        LinearLayout actions=row(root);showPage=button(actions,"显示网页",()->show(!visible));
        cancel=button(actions,"取消下载",()->{stopJob();message("下载已取消");});cancel.setVisibility(View.GONE);
        results=new LinearLayout(this);results.setOrientation(LinearLayout.VERTICAL);
        list=new ScrollView(this);list.addView(results);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        web=new WebView(this);root.addView(web,new LinearLayout.LayoutParams(-1,0,2));show(false);
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
        userAgent=settings.getUserAgentString();
        web.setDownloadListener((url,agent,disposition,mime,length)->{
            if(!scanningPage || Media.address(url)==null)return;
            if(readList(url,mime==null?"":mime))return;
            String label=URLUtil.guessFileName(url,disposition,mime);
            URI named=Media.address("https://file.invalid/"+Uri.encode(label));
            String fmt=named==null?"":Media.format(named,mime==null?"":mime);
            candidate(url,mime==null?"":mime,fmt,label);
        });
        if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
            WebViewCompat.addWebMessageListener(web,"ListeningDeskTracks",Collections.singleton("*"),
                (view,msg,origin,main,reply)->{
                    if(Media.address(origin.toString())==null || main || !scanningPage || isDestroyed() || msg.getType()!=WebMessageCompat.TYPE_STRING)return;
                    String body=msg.getData();
                    if(body==null || body.length()>48000)return;
                    try{readHits(new JSONArray(body));}catch(JSONException ignored){}
                });
        }
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                String next=r.getUrl().toString();
                if(r.isForMainFrame() && Media.miniProgram(next)){offerMiniProgram(next);return true;}
                return Media.address(next)==null;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){
                generation++;polling=false;current=url;address.setText(url);tracks.clear();results.removeAllViews();
                if(!scanningPage)return;
                mainPageFailed=false;
                requestedLists.clear();
                readList(url,"");
                needsPlayback=false;show(visible);
                handler.removeCallbacks(manualHint);
                message("正在自动查找音轨…");
                candidate(url,"","","");
            }
            @Override public void onPageFinished(WebView v,String url){
                if(!scanningPage || !url.equals(current))return;
                web.evaluateJavascript(observe,null);schedule(0);
                handler.removeCallbacks(manualHint);
                if(tracks.isEmpty() && !needsPlayback && !mainPageFailed)
                    handler.postDelayed(manualHint,10000);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                String url=r.getUrl().toString();
                int ticket=generation;
                URI u=Media.address(url);
                if(u!=null && !Media.format(u,"").isEmpty())
                    runOnUiThread(()->{if(!isDestroyed() && scanningPage && ticket==generation)candidate(url,"","","");});
                return null;
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError error){
                if(r.isForMainFrame() && tracks.isEmpty()){mainPageFailed=true;handler.removeCallbacks(manualHint);message("网页加载失败："+error.getDescription());}
            }
        });
        try {
            example=asset("example.txt").trim();loadRules(getPreferences(0).getString("rules",""));
        } catch(Exception e){
            try{loadRules("");}catch(Exception bad){message("内置规则读取失败");}
        }
        if(state!=null){
            String saved=state.getString("savePath");
            if(saved!=null){File f=new File(saved);if(getCacheDir().equals(f.getParentFile()) && f.isFile()){pending=f;filename=state.getString("saveName");}}
            String last=state.getString("url","");if(!last.isEmpty())open(last);
        }
    }
    private String asset(String name)throws IOException{
        try(InputStream in=getAssets().open(name)){return read(in,200000);}
    }
    private static String read(InputStream in,int limit)throws IOException{
        if(in==null)throw new IOException("文件不可读");
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];
        for(int n;(n=in.read(buf))!=-1;){if(out.size()+n>limit)throw new IOException("文件过大");out.write(buf,0,n);}
        return out.toString("UTF-8");
    }
    private void loadRules(String extra)throws Exception{
        JSONArray rules=new JSONObject(asset("site-rules.json")).getJSONArray("rules");
        if(!extra.isEmpty()){
            JSONObject file=new JSONObject(extra);JSONArray added=file.getJSONArray("rules");
            if(file.getInt("version")!=1||added.length()>64)throw new IOException("规则格式无效");
            for(int i=0;i<added.length();i++){
                JSONObject r=added.getJSONObject(i);r.getString("host");r.getString("pagePathPrefix");r.getJSONArray("dom");
                JSONArray js=r.getJSONArray("json");for(int j=0;j<js.length();j++){JSONObject rule=js.getJSONObject(j);
                    rule.getString("responseHost");rule.getString("responsePathPrefix");if(!rule.getString("urlPointer").startsWith("/"))throw new IOException("字段路径无效");}
                rules.put(r);
            }
        }
        discovery=asset("Discovery.js")+"("+rules+")";
        observe=asset("Observe.js")+"("+rules+");\n"+asset("Catalog.js")+";\n"+asset("FrameTracks.js")+"("+asset("Discovery.js")+","+rules+")";
        if(hook!=null)hook.remove();
        if(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT))
            hook=WebViewCompat.addDocumentStartJavaScript(web,observe,Collections.singleton("*"));
    }
    private void more(){
        new AlertDialog.Builder(this).setItems(new String[]{"打开书链示例","粘贴链接","导入站点规则","刷新网页"},(d,n)->{
            if(n==0)open(example);
            if(n==1){android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                ClipData data=cb.getPrimaryClip();if(data!=null&&data.getItemCount()>0)open(String.valueOf(data.getItemAt(0).coerceToText(this)));}
            if(n==2)pick(RULES,"*/*");if(n==3 && scanningPage)web.reload();
        }).show();
    }
    private void pick(int code,String type){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        startActivityForResult(i,code);
    }
    private void camera(){
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);return;
        }
        new IntentIntegrator(this).setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
            .setPrompt("将教材二维码放入框内").setOrientationLocked(false).setBeepEnabled(false).initiateScan();
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] values){
        super.onRequestPermissionsResult(code,perms,values);
        if(code==CAMERA){if(values.length>0 && values[0]==PackageManager.PERMISSION_GRANTED)camera();
            else message("相机权限未开启。可以在系统设置中允许相机，或使用相册识码。");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        IntentResult scan=IntentIntegrator.parseActivityResult(code,result,data);
        if(scan!=null){if(scan.getContents()!=null)open(scan.getContents());return;}
        if(code==SAVE){if(result==RESULT_OK && data!=null && data.getData()!=null)saveTo(data.getData());else {stopJob();message("已取消保存");}return;}
        if(result!=RESULT_OK || data==null || data.getData()==null)return;
        Uri uri=data.getData();
        if(code==PHOTO){
            int request=++imageRequest;message("正在识别图片…");
            workers.execute(()->{try{String found=QrImage.read(getContentResolver(),uri);
                runOnUiThread(()->{if(request!=imageRequest || isDestroyed())return;if(found!=null)open(found);else message("未发现普通二维码。圆形小程序码请用微信扫一扫；方形二维码可裁剪后重试。");});
            }catch(Exception e){runOnUiThread(()->{if(request==imageRequest)message("无法读取图片");});}});
        }else if(code==RULES){
            try(InputStream in=getContentResolver().openInputStream(uri)){String body=read(in,131072);loadRules(body);
                getPreferences(0).edit().putString("rules",body).apply();if(scanningPage)web.reload();message("已导入站点规则");}
            catch(Exception e){message("无法导入规则："+e.getMessage());}
        }
    }
    private void open(String raw){
        if(Media.miniProgram(raw)){imageRequest++;offerMiniProgram(raw.trim());return;}
        imageRequest++;URI u=Media.address(raw);
        if(u==null){message("需要包含 HTTP 或 HTTPS 网页链接的普通二维码。");return;}
        address.setText(u.toString());address.clearFocus();
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);
        current=u.toString();scanningPage=true;generation++;polling=false;
        tracks.clear();results.removeAllViews();candidate(current,"","","");web.loadUrl(current);
    }
    private void offerMiniProgram(String link){
        handler.removeCallbacks(manualHint);
        boolean text=link.startsWith("#小程序://");
        String detail=text?"这是微信小程序口令。请从微信里的原入口打开，或用微信扫一扫扫描教材上的小程序码。":
            "这个链接会进入微信。听力拾音只能识别自己窗口内的网页音频。";
        AlertDialog.Builder box=new AlertDialog.Builder(this).setTitle("微信小程序入口")
            .setMessage(detail+" 如果小程序提供配套网页或下载链接，可以复制后回到这里粘贴识别。")
            .setNegativeButton("返回",null);
        if(!text)box.setPositiveButton("打开入口",(d,n)->{
            Uri target=Uri.parse(link);
            Intent intent=new Intent(Intent.ACTION_VIEW,target);
            if("weixin".equalsIgnoreCase(target.getScheme()))intent.setPackage("com.tencent.mm");
            try{startActivity(intent);}catch(ActivityNotFoundException e){message("未找到可打开此链接的应用，请检查微信是否已安装。");}
        });
        box.show();
    }
    private void show(boolean value){visible=value;web.setVisibility(value?View.VISIBLE:View.GONE);showPage.setText(value?"收起网页":needsPlayback?"打开网页播放":"显示网页");}
    private void schedule(long delay){handler.removeCallbacks(poll);if(foreground&&scanningPage)handler.postDelayed(poll,delay);}
    private final Runnable poll=new Runnable(){public void run(){
        if(!foreground||!scanningPage||isDestroyed()||discovery==null)return;
        if(!polling){
            int ticket=generation;polling=true;
            web.evaluateJavascript("JSON.stringify(("+discovery+").concat(window.__listeningRead?.() || [],window.__listeningCatalog?.() || []))",encoded->{
                if(ticket!=generation || isDestroyed())return;polling=false;
                try{Object text=new JSONTokener(encoded).nextValue();if(!(text instanceof String))return;
                    JSONArray a=new JSONArray((String)text);
                    readHits(a);
                }catch(Exception ignored){}
            });
        }
        schedule(1500);
    }};
    private void readHits(JSONArray a)throws JSONException{
                    for(int i=0;i<Math.min(a.length(),400);i++){
                        JSONObject hit=a.getJSONObject(i);
                        String format=hit.optString("format");
                        if(format.isEmpty() && "音频播放器".equals(hit.optString("source")))format="AUDIO";
                        candidate(hit.optString("url"),hit.optString("mime"),format,hit.optString("name"));
                    }
    }
    private void candidate(String url,String mime,String given,String title){
        URI u=Media.address(url);if(u==null||tracks.containsKey(url)||tracks.size()>=200)return;
        String fmt=Media.format(u,mime);if(fmt.isEmpty()&&given.matches("[A-Za-z0-9]{1,8}"))fmt=given.toUpperCase(Locale.ROOT);
        if(fmt.isEmpty())return;tracks.put(url,fmt);
        handler.removeCallbacks(manualHint);
        if(needsPlayback){needsPlayback=false;show(visible);}
        String label=title.isEmpty()?Uri.parse(url).getLastPathSegment():title;
        if(label==null||label.isEmpty())label=u.getHost();
        final String name=label,format=fmt;
        Button item=new Button(this);item.setAllCaps(false);item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        item.setText(format+"   "+name+"\n"+u.getHost());results.addView(item);
        item.setOnClickListener(v->new AlertDialog.Builder(this).setTitle(name)
            .setItems(format.equals("ZIP")?new String[]{"保存听力资源包","复制链接"}:new String[]{"保存音频","复制链接","打开播放"},(d,n)->{
                if(n==0)download(u,name,format);if(n==1){((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE))
                    .setPrimaryClip(ClipData.newPlainText("音频链接",url));message("已复制链接");}
                if(n==2){show(true);open(url);}
            }).show());
        message("已发现 "+tracks.size()+" 条音频，点选可播放或保存。");
    }
    private boolean readList(String url,String mime){
        URI u=Media.address(url);
        if(u==null || !AudioList.accepts(u,mime))return false;
        if(requestedLists.size()>=8 || !requestedLists.add(url))return true;
        int ticket=generation;
        workers.execute(()->{
            try{
                JSONArray items=AudioList.read(u,userAgent);
                runOnUiThread(()->{
                    if(isDestroyed() || generation!=ticket)return;
                    try{readHits(items);}catch(JSONException ignored){}
                });
            }catch(Exception ignored){/* WebView discovery remains active. */}
        });
        return true;
    }
    private void download(URI u,String name,String fmt){
        if(pending!=null){message("已有下载进行中");return;}
        int ticket=++job;
        try{pending=File.createTempFile("track-",".tmp",getCacheDir());}
        catch(IOException e){message("无法创建下载文件");return;}
        String ext=Media.stream(fmt)?"m4a":fmt.equals("AUDIO")?"audio":fmt.toLowerCase(Locale.ROOT);
        String base=name.replaceAll("[^\\p{L}\\p{N}._ -]","_");if(base.length()>96)base=base.substring(0,96);
        filename=base.toLowerCase(Locale.ROOT).endsWith("."+ext)?base:base+"."+ext;
        message("正在准备音频…");cancel.setVisibility(View.VISIBLE);File output=pending;
        if(Media.stream(fmt)){
            try{
                MediaItem media=new MediaItem.Builder().setUri(u.toString())
                    .setMimeType(fmt.equals("HLS")?"application/x-mpegURL":"application/dash+xml").build();
                transformer=new Transformer.Builder(this).setAudioMimeType("audio/mp4a-latm").addListener(new Transformer.Listener(){
                    @Override public void onCompleted(Composition c,ExportResult r){if(ticket==job){transformer=null;chooseSave();}}
                    @Override public void onError(Composition c,ExportResult r,ExportException e){failed(ticket,"流音频导出失败："+e.getMessage());}
                }).build();
                transformer.start(new EditedMediaItem.Builder(media).setRemoveVideo(true).build(),output.getAbsolutePath());
            }catch(Exception e){failed(ticket,"此设备无法导出该音轨");}
        }else{
            final AudioTransfer task=new AudioTransfer();transfer=task;String referer=current;
            workers.execute(()->{try{task.download(u,referer,userAgent,output);
                if(fmt.equals("ZIP"))try(java.util.zip.ZipFile archive=new java.util.zip.ZipFile(output)){
                    if(!archive.stream().anyMatch(e->!e.isDirectory() && e.getName().toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|wav|ogg|aac|flac|wma|opus)$")))
                        throw new IOException("资源包中未发现音频");
                }
                runOnUiThread(()->{if(job==ticket){transfer=null;chooseSave();}});}
                catch(Exception e){runOnUiThread(()->failed(ticket,"下载失败："+e.getMessage()));}});
        }
    }
    private void chooseSave(){
        cancel.setVisibility(View.GONE);message("音频已准备好，请选择保存位置");
        try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(filename.toLowerCase(Locale.ROOT).endsWith(".zip")?"application/zip":"audio/*").putExtra(Intent.EXTRA_TITLE,filename),SAVE);}
        catch(ActivityNotFoundException e){failed(job,"无法打开系统文件选择器");}
    }
    private void saveTo(Uri uri){
        final File source=pending;if(source==null){message("暂存文件已失效，请重新下载");return;}
        int ticket=job;message("正在保存…");
        workers.execute(()->{
            try(InputStream in=new FileInputStream(source);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();byte[] b=new byte[32768];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);
            }catch(Exception e){runOnUiThread(()->failed(ticket,"保存失败，请检查可用空间和目录权限。"));return;}
            runOnUiThread(()->{if(ticket==job){stopJob();message("音频已保存");}});
        });
    }
    private void failed(int ticket,String msg){if(ticket==job){stopJob();message(msg);}}
    private void stopJob(){job++;if(transfer!=null){transfer.cancel();transfer=null;}
        if(transformer!=null){transformer.cancel();transformer=null;}if(pending!=null){pending.delete();pending=null;}
        cancel.setVisibility(View.GONE);}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("url",current);
        if(pending!=null && transfer==null && transformer==null){out.putString("savePath",pending.getPath());out.putString("saveName",filename);}}
    @Override protected void onResume(){super.onResume();foreground=true;web.onResume();schedule(0);}
    @Override protected void onPause(){foreground=false;handler.removeCallbacks(poll);web.onPause();super.onPause();}
    @Override public void onBackPressed(){if(visible&&web.canGoBack()){web.goBack();return;}if(visible){show(false);return;}super.onBackPressed();}
    @Override protected void onDestroy(){handler.removeCallbacks(poll);handler.removeCallbacks(manualHint);stopJob();imageRequest++;workers.shutdownNow();
        if(hook!=null)hook.remove();root.removeView(web);web.destroy();super.onDestroy();}
}
