// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import android.app.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.Xml;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import android.opengl.GLSurfaceView;
import android.opengl.GLES30;
import javax.microedition.khronos.opengles.GL10;
import javax.microedition.khronos.egl.EGLConfig;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Home extends Activity {
    static { System.loadLibrary("opentd"); }
    native int paint(int mode,int id,int radius,float[] pose,int[] palette);
    native byte[] exportMap() throws IOException;
    native byte[] run(byte[] vox, byte[] lua, int[] frame, float[] touch, double dt);
    native String render(int w,int h,float[] input,float dt,boolean init);
    static final int MINT=0xff73ebc2;
    Launcher launcher;
    int category,section;
    final int[] positions=new int[5],offsets=new int[5];
    final java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
    java.util.concurrent.Future<?> indexing;
    TextView status;
    Board board;
    File journal;
    boolean active;
    volatile boolean enhanced;
    long last;

    int dp(int v) { return Math.round(v*getResources().getDisplayMetrics().density); }
    synchronized void log(String s) {
        if(journal.length()>131072) journal.delete();
        try(FileWriter out=new FileWriter(journal,true)) {
            out.write(new Date()+" "+s.replace('\n',' ')+"\n");
        } catch(IOException ignored) {}
    }
    public void onCreate(Bundle b) {
        super.onCreate(b);
        enhanced=getPreferences(MODE_PRIVATE).getBoolean("enhanced",true);
        status=new TextView(this);
        journal=new File(getFilesDir(),"beta.log");
        log("openTD 0.10.0-beta.1 / Android API "+Build.VERSION.SDK_INT+" / "+Build.SUPPORTED_ABIS[0]);
        section=b==null?0:b.getInt("section",0);
        category=b==null?0:b.getInt("tab",0);
    }
    protected void onSaveInstanceState(Bundle state){
        state.putInt("section",section);state.putInt("tab",category);
        super.onSaveInstanceState(state);
    }
    boolean allowed(){
        return Build.VERSION.SDK_INT>=30?Environment.isExternalStorageManager():
            checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    void permission(){
        if(Build.VERSION.SDK_INT<30){
            if(!allowed())requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},8);
            else refresh();
            return;
        }
        try{
            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:"+getPackageName())));
        }catch(ActivityNotFoundException e){
            try{startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));}
            catch(ActivityNotFoundException ex){error(ex);}
        }
    }
    public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==8 && board==null)refresh();
        else if(code==8 && board.studio.screen.equals("save"))board.studio.saveForm();
    }
    void refresh(){
        if(indexing!=null)indexing.cancel(true);
        launcher=new Launcher(this);
        indexing=worker.submit(launcher::index);
    }
    void menu(){
        if(board!=null){board.removeCallbacks(clock);board.onPause();}
        board=null;
        run(null,null,null,null,0);
        refresh();
    }
    void error(Exception e) {
        String s=e.getClass().getSimpleName()+" • "+e.getMessage();
        log(s); status.setText(s);
    }
    static byte[] read(InputStream in,int max)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for(int n;(n=in.read(buf))!=-1;) {
            if(n>max-out.size()) throw new IOException("Превышен размер файла");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null) return;
        try {
            if(request==1 || request==3) {
                scan(data.getData(),request==3);
            } else if(request==2) {
                try(OutputStream out=getContentResolver().openOutputStream(data.getData());
                    InputStream in=new FileInputStream(journal)) {out.write(read(in,1<<20));}
                Toast.makeText(this,"Журнал сохранён",Toast.LENGTH_SHORT).show();
            }
        } catch(Exception e) { error(e); }
    }
    static void collect(ContentResolver resolver,android.net.Uri root,String id,String prefix,
                        Catalog catalog,Set<String> seen,int depth)throws IOException {
        if(depth>12 || seen.size()>=512)throw new IOException("Слишком много каталогов. Выбери папку с модами.");
        if(!seen.add(id))return;
        android.net.Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(root,id);
        String[] cols={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE};
        try(android.database.Cursor cur=resolver.query(children,cols,null,null,null)){
            if(cur==null)throw new IOException("Нет доступа к каталогу");
            while(cur.moveToNext()){
                String child=cur.getString(0),name=cur.getString(1);
                if(name==null || name.contains("/"))throw new IOException("Недопустимое имя файла");
                String path=Catalog.valid(prefix+name);
                if(Document.MIME_TYPE_DIR.equals(cur.getString(2))){
                    collect(resolver,root,child,path+"/",catalog,seen,depth+1);
                } else {
                    android.net.Uri file=DocumentsContract.buildDocumentUriUsingTree(root,child);
                    catalog.add(path,()->resolver.openInputStream(file));
                }
            }
        }
    }
    boolean scanning;
    void scan(android.net.Uri uri,boolean folder) {
        if(scanning)return;
        scanning=true;
        status.setText("Поиск сценариев и скриптов…");
        new Thread(()->{
            try {
                Catalog found;
                if(folder){
                    found=new Catalog();
                    collect(getContentResolver(),uri,DocumentsContract.getTreeDocumentId(uri),"",
                        found,new HashSet<>(),0);
                } else {
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException("Не удалось открыть ZIP");
                        found=Catalog.zip(in);
                    }
                }
                List<String> choices=found.choices();
                runOnUiThread(()->{
                    scanning=false;
                    if(!isFinishing() && !isDestroyed() && board==null)select(found,choices);
                });
            } catch(Exception e){runOnUiThread(()->{scanning=false;if(board==null)error(e);});}
        },"openTD-index").start();
    }
    void select(Catalog c,List<String> choices) {
        String[] names=new String[choices.size()];
        boolean[] checked=new boolean[names.length];
        for(int i=0;i<names.length;i++){
            String path=choices.get(i),p=path.toLowerCase(Locale.ROOT);
            names[i]=(p.endsWith(".lua")?"Скрипт":p.endsWith(".vox")?"Модель":"Сцена")+"  ·  "+path;
        }
        checked[0]=names.length==1;
        Launcher page=launcher;
        page.begin("Импорт   ·   "+names.length);
        page.note(Launcher.TABS[category],"Выберите до 32 модов. EXE и библиотеки пропущены — "+c.programs);
        for(int i=0;i<names.length;i++){
            int n=i;
            CheckBox box=new CheckBox(this);
            box.setTextColor(page.INK);box.setText(names[i]);box.setChecked(checked[i]);
            box.setButtonTintList(android.content.res.ColorStateList.valueOf(page.accent));
            box.setOnCheckedChangeListener((b,on)->checked[n]=on);
            page.content.addView(box,-1,-2);
        }
        page.note("Подтверждение","Я имею право использовать выбранные файлы в openTD и доверяю им. Поддержка Lua и XML частичная.");
        page.action("Подтверждаю и импортирую",v->{
            List<String> chosen=new ArrayList<>();
            for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(choices.get(i));
            if(chosen.isEmpty() || chosen.size()>32){
                page.scroll.scrollTo(0,0);status.setText("Выбери от 1 до 32 модов");return;
            }
            page.navigate(0);importMods(c,chosen);
        });
        page.action("Отмена",v->page.navigate(2));
    }
    void importMods(Catalog c,List<String> paths) {
        if(scanning)return;
        scanning=true;
        final int tab=category;
        status.setText("Импорт…");
        new Thread(()->{
            StringBuilder errors=new StringBuilder();
            int ok=0,budget=32<<20;
            for(String path:paths)try{
                Mod m=new Mod(c,path);
                byte[] zip=Catalog.pack(m.info,m.vox,m.lua);
                if(zip.length>budget)throw new IOException("Лимит одного импорта 32 МиБ");
                budget-=zip.length;
                saveMod(zip,tab);
                ok++;
            } catch(Exception e){
                errors.append(path).append(" — ").append(e.getMessage()).append('\n');
            }
            String result="Импортировано "+ok+" из "+paths.size();
            log(result);
            runOnUiThread(()->{
                scanning=false;
                if(isDestroyed() || isFinishing() || board!=null)return;
                menu();Toast.makeText(this,result,Toast.LENGTH_SHORT).show();
                if(errors.length()>0)launcher.message(result,errors.toString());
            });
        },"openTD-import").start();
    }
    void saveMod(byte[] zip,int tab)throws IOException {
        File tmp=File.createTempFile("import",".tmp",getFilesDir());
        try {
            try(FileOutputStream file=new FileOutputStream(tmp)){file.write(zip);}
            String file=UUID.randomUUID()+".zip";
            if(!tmp.renameTo(new File(getFilesDir(),file)))throw new IOException("Ошибка записи");
            getPreferences(MODE_PRIVATE).edit().putInt("tab/"+file,tab).apply();
        } finally {tmp.delete();}
        log("ZIP imported "+zip.length);
    }
    static class Mod {
        String name,author,desc,sourcePath;
        boolean edited;
        byte[] sceneLua;
        byte[] info,vox,lua=new byte[0];
        static String field(Properties p,String key,String fallback) {
            String s=p.getProperty(key,fallback);
            return s.substring(0,Math.min(300,s.length()));
        }
        Mod(InputStream in)throws Exception {this(Catalog.zip(in),null);}
        Mod(Catalog files,String entry)throws Exception {
            if(entry==null)entry=files.choices().get(0);
            String base=entry.substring(0,entry.lastIndexOf('/')+1);
            String fallback=base.isEmpty()?entry:base.substring(0,base.length()-1);
            Properties p=new Properties();
            if(files.data.containsKey(base+"info.txt")){
                info=files.load(base+"info.txt",16384);
                p.load(new StringReader(new String(info,UTF_8)));
            }
            edited="openTD".equals(p.getProperty("editor"));
            name=field(p,"name",fallback);
            author=field(p,"author","Автор неизвестен");
            desc=field(p,"description","Без описания");
            if(p.getProperty("name")==null){
                p.setProperty("name",name);
                ByteArrayOutputStream buf=new ByteArrayOutputStream();
                p.store(buf,null);info=buf.toByteArray();
            }
            String lower=entry.toLowerCase(Locale.ROOT);
            if(lower.endsWith(".vox")){vox=files.load(entry,4<<20);checkVox();return;}
            if(lower.endsWith(".lua")){lua=files.script(base,entry);return;}
            String xml=new String(files.load(entry,65536),UTF_8);
            if(xml.contains("<!")) throw new IOException("XML: декларации не поддерживаются");
            XmlPullParser x=Xml.newPullParser();
            x.setInput(new StringReader(xml));
            boolean hasScript=false;
            while(x.next()!=XmlPullParser.END_DOCUMENT) {
                if(x.getEventType()!=XmlPullParser.START_TAG)continue;
                String tag=x.getName();
                if(x.getDepth()==1 && tag.equals("scene"))continue;
                String path=x.getAttributeValue(null,"file");
                if(x.getDepth()!=2 || path==null)throw new IOException("XML: не поддерживается "+tag);
                if(path.regionMatches(true,0,"MOD/",0,4))path=path.substring(4);
                else if(path.startsWith("./"))path=path.substring(2);
                path=base+Catalog.valid(path);
                if(tag.equals("vox") && vox==null && path.toLowerCase(Locale.ROOT).endsWith(".vox"))
                    vox=files.load(path,4<<20);
                else if(tag.equals("script") && !hasScript && path.toLowerCase(Locale.ROOT).endsWith(".lua")){
                    lua=files.script(base,path);hasScript=true;
                } else throw new IOException("XML: нужен один VOX и не более одного Lua");
            }
            checkVox();
        }
        void checkVox()throws IOException {
            if(vox==null || vox.length<20 || vox[0]!='V' || vox[1]!='O' || vox[2]!='X' || vox[3]!=' ')
                throw new IOException("Нет корректной модели VOX");
        }
    }
    Set<String> enabled(){
        return new TreeSet<>(getPreferences(MODE_PRIVATE).getStringSet("addons",Collections.emptySet()));
    }
    void settings(String key){
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        LinearLayout box=launcher.content;
        String[] names={"Солнце","Дымка","Гравитация"};
        SeekBar[] bars=new SeekBar[3];
        for(int i=0;i<bars.length;i++){
            TextView label=new TextView(this);
            label.setTextColor(launcher.INK);box.addView(label);
            SeekBar bar=bars[i]=new SeekBar(this);
            bar.setMax(175);
            bar.setThumbTintList(android.content.res.ColorStateList.valueOf(launcher.accent));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(launcher.accent));
            String name=names[i];
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar b,int v,boolean user){label.setText(name+"  ·  "+(v+25)+"%");}
                public void onStartTrackingTouch(SeekBar b){}
                public void onStopTrackingTouch(SeekBar b){}
            });
            bar.setProgress(prefs.getInt(key+i,100)-25);
            label.setText(name+"  ·  "+(bar.getProgress()+25)+"%");
            box.addView(bar);
        }
        launcher.action("Сохранить параметры",v->{
            SharedPreferences.Editor e=prefs.edit();
            for(int i=0;i<3;i++)e.putInt(key+i,25+bars[i].getProgress());
            e.apply();launcher.navigate(0);
        });
        launcher.action("Сбросить параметры",v->{
            for(SeekBar bar:bars)bar.setProgress(75);
            SharedPreferences.Editor e=prefs.edit();
            for(int i=0;i<3;i++)e.remove(key+i);
            e.apply();
        });
    }
    void play(Mod m,String key) {
        try {
            launcher=null;
            log("start vox="+m.vox.length+" lua="+m.lua.length);
            board=new Board();

            for(int i=0;i<3;i++)board.input[14+i]=getPreferences(MODE_PRIVATE).getInt(key+i,100)/100f;
            FrameLayout viewport=new FrameLayout(this);
            viewport.setMotionEventSplittingEnabled(true);
            viewport.addView(board);
            viewport.addView(board.hud);
            LinearLayout top=dock(viewport,Gravity.TOP|Gravity.RIGHT,8);
            LinearLayout extras=dock(viewport,Gravity.TOP|Gravity.RIGHT,62);
            extras.setVisibility(View.GONE);
            control(top,"•••",v->extras.setVisibility(extras.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE))
                .setContentDescription("Свет, время суток, камера и сброс");
            LinearLayout home=dock(viewport,Gravity.TOP|Gravity.LEFT,8);
            control(home,"Ⅱ  Пауза",v->board.studio.pause());
            status=badge(viewport,Gravity.TOP|Gravity.CENTER_HORIZONTAL,10,46);
            board.custom=badge(viewport,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,78,36);
            board.stats=badge(viewport,Gravity.TOP|Gravity.LEFT,64,32);
            board.stats.setTypeface(Typeface.MONOSPACE);
            board.stats.setTextSize(11);
            board.stats.setMaxLines(3);
            String[] skies={"День","Закат","Ночь","Цикл"};
            control(extras,skies[0],v->{
                board.sky=(board.sky+1)%skies.length;
                ((Button)v).setText(skies[board.sky]);
                log("sky="+board.sky);
            });
            control(extras,"Свет",v->{
                board.flash=!board.flash;
                ((Button)v).setText(board.flash?"Свет ✓":"Свет");
            });
            control(extras,"Сброс",v->board.reset());
            LinearLayout bar=dock(viewport,Gravity.BOTTOM|Gravity.RIGHT,14);
            String[] names={"Кирка","Бур","Молот"};
            control(bar,"Бур ↻",v->{
                board.tool=(board.tool+1)%3;
                ((Button)v).setText(names[board.tool]+" ↻");
                board.hud.invalidate();
            });
            board.hit=control(bar,"Удар",v->board.use(0,0));
            board.hit.setBackground(pill(MINT));
            board.hit.setTextColor(Color.BLACK);
            Button low=control(bar,"Присесть",null);
            low.setOnTouchListener((v,e)->{
                boolean hold=e.getActionMasked()==MotionEvent.ACTION_DOWN || e.getActionMasked()==MotionEvent.ACTION_MOVE;
                if(board!=null && board.low!=hold) {
                    board.low=hold;
                    log("crouch="+hold);
                }
                v.setPressed(hold);
                return true;
            });
            Button jump=control(bar,"Прыжок",null);
            jump.setOnTouchListener((v,e)->{
                if(board!=null && e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    board.jump.set(true);
                    log("jump crouch="+board.low);
                }
                return true;
            });
            control(extras,"Орбита",v->{
                board.first=!board.first;
                board.reset();
                ((Button)v).setText(board.first?"Орбита":"Игрок");
                low.setVisibility(board.first?View.VISIBLE:View.GONE);
                jump.setVisibility(low.getVisibility());
                log("firstPerson="+board.first);
            });
            board.studio=new Studio(this,viewport,m,key);
            setContentView(viewport);
            last=SystemClock.uptimeMillis();
            step(m,null);
            if(board!=null) board.postDelayed(clock,100);
        } catch(Exception e) { menu();error(e); }
    }
    void step(Mod m,float[] touch) {
        long now=SystemClock.uptimeMillis();
        byte[] reply=run(m==null?null:m.vox,m==null?null:m.lua,board.frame,touch,Math.min(.25,(now-last)/1000.0));
        last=now;
        if(reply.length>0 && reply[0]==0) {
            menu(); error(new IOException(new String(reply,1,reply.length-1,UTF_8))); return;
        }
        int split=board.frame[15];
        String text=new String(reply,0,split,UTF_8);
        String extra=new String(reply,split,reply.length-split,UTF_8);
        int color=0xff000000|board.frame[12];
        boolean aim=board.aim && board.frame[13]!=0;
        if(color!=board.accent || aim!=board.reticle){
            board.accent=color;board.reticle=aim;board.hud.invalidate();
            board.hit.setBackground(pill(color));
            board.hit.setTextColor(Color.red(color)*3+Color.green(color)*6+Color.blue(color)>1460?Color.BLACK:Color.WHITE);
        }
        status.setVisibility(board.goals && board.frame[14]!=0 && !text.isEmpty()?View.VISIBLE:View.GONE);
        board.custom.setTextColor(color);board.custom.setText(extra);
        board.custom.setVisibility(extra.isEmpty()?View.GONE:View.VISIBLE);
        if(!text.contentEquals(status.getText())) {
            status.setText(text);
            if(board.frame[3]>0) log("objective changed removed="+board.frame[3]);
        }
        if(board.frame[10]!=board.lastBroken || board.frame[7]!=board.lastImpact || board.frame[5]==0 && board.inMotion) {
            log("physics bodies="+board.frame[6]+" impacts="+board.frame[7]+" peakSpinMilliRad="+board.frame[8]
                +" moving="+board.frame[5]+" culled="+board.frame[9]+" broken="+board.frame[10]+" rebuilds="+board.frame[11]);
            board.lastBroken=board.frame[10];
            board.lastImpact=board.frame[7];
        }
        board.inMotion=board.frame[5]>0;
        if(m!=null || touch!=null) {
            log("scene "+board.frame[0]+"x"+board.frame[1]+"x"+board.frame[2]+" tool="+board.tool+" removed="+board.frame[3]+" faces="+board.frame[4]+" falling="+board.frame[5]+" stepMs="+(SystemClock.uptimeMillis()-now));

        }
    }
    final Runnable clock=new Runnable() {
        public void run() {
            if(board==null || !active || board.state!=0) return;
            step(null,null);
            if(board!=null) board.postDelayed(this,100);
        }
    };
    android.graphics.drawable.GradientDrawable pill(int color){
        android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(dp(18));shape.setStroke(dp(1),0x38ffffff);return shape;
    }
    void anchor(FrameLayout root,View child,int gravity,int inset,int height){
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,height,gravity);
        lp.setMargins(dp(10),dp(inset),dp(10),dp(inset));root.addView(child,lp);
    }
    LinearLayout dock(FrameLayout root,int gravity,int inset){
        LinearLayout row=new LinearLayout(this);
        row.setMotionEventSplittingEnabled(true);anchor(root,row,gravity,inset,dp(48));return row;
    }
    TextView badge(FrameLayout root,int gravity,int inset,int percent){
        TextView t=new TextView(this);
        t.setGravity(Gravity.CENTER);t.setMaxLines(2);t.setTextColor(Color.WHITE);
        t.setTextSize(13);t.setBackground(pill(0xc012171c));t.setVisibility(View.GONE);
        t.setMaxWidth(dp(getResources().getConfiguration().screenWidthDp*percent/100));
        t.setPadding(dp(13),dp(8),dp(13),dp(8));anchor(root,t,gravity,inset,-2);return t;
    }
    Button control(LinearLayout row,String text,View.OnClickListener action){
        Button b=new Button(this);
        b.setAllCaps(false);b.setText(text);b.setTextSize(13);b.setTextColor(Color.WHITE);
        b.setPadding(dp(3),0,dp(3),0);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x66ffffff),pill(0xd212171c),null));
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(Math.min(84,getResources().getConfiguration().screenWidthDp/8)),-1);
        lp.leftMargin=dp(5);row.addView(b,lp);return b;
    }
    public void onPause() {
        active=false;
        if(board!=null) { board.removeCallbacks(clock);board.releaseInput();board.onPause(); }
        super.onPause();
    }
    public void onResume() {
        super.onResume();active=true;
        if(board!=null) {
            board.onResume();board.resetTiming=true;
            if(board.state==0)board.post(clock);
            else if(board.studio.screen.equals("save") && allowed())board.studio.saveForm();
            return;
        }
        refresh();
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        if(!allowed() && !prefs.getBoolean("asked",false)){
            prefs.edit().putBoolean("asked",true).apply();
            launcher.begin("Папка openTD");
            launcher.note("Доступ ко всем файлам","Для автопоиска в общей папке openTD Android требует широкое разрешение. Менеджер сканирует только openTD. Без разрешения доступны встроенные карты и ручной импорт.");
            launcher.action("Открыть доступ",v->permission());
            launcher.action("Позже",v->launcher.navigate(0));
        }
    }
    public void onBackPressed() {
        if(board!=null)board.studio.back();
        else if(launcher!=null && (section!=0 || launcher.sub))launcher.navigate(launcher.sub?section:0);
        else super.onBackPressed();
    }
    protected void onDestroy() {
        if(board!=null) { board.removeCallbacks(clock);board=null;run(null,null,null,null,0); }
        worker.shutdownNow();
        super.onDestroy();
    }
    class Board extends GLSurfaceView implements GLSurfaceView.Renderer {
        int lastImpact,lastBroken;
        boolean inMotion;
        final int[] frame=new int[16];
        final SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        Studio studio;
        volatile int state;
        volatile boolean resetTiming;
        int resolution=prefs.getInt("resolution",0);
        volatile boolean aim=prefs.getBoolean("aim",true),goals=prefs.getBoolean("objective",true),debug=prefs.getBoolean("stats",false);
        int accent=MINT;
        boolean reticle=true;
        TextView stats,custom;
        Button hit;
        int windowFrames;
        double sum,sum2;
        long windowStart;
        final float[] input=new float[22];
        final int slop=ViewConfiguration.get(Home.this).getScaledTouchSlop();
        final ScaleGestureDetector pinch;
        final View hud;
        volatile float yaw=0,pitch=-.12f,zoom=1.87f,forward,strafe;
        volatile int tool=1,sky;
        volatile long strike;
        final java.util.concurrent.atomic.AtomicBoolean jump=new java.util.concurrent.atomic.AtomicBoolean();
        volatile boolean first=true,low,flash;
        final java.util.concurrent.atomic.AtomicBoolean spawn=new java.util.concurrent.atomic.AtomicBoolean();
        float downX,downY,baseYaw,basePitch,stickX,stickY;
        boolean moved,multi,failed;
        int walk=-1,look=-1,width,height,frames;
        long previous,sample;
        double meanMs,jitterMs;
        Board() {
            super(Home.this);
            hud=new View(Home.this) {
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                protected void onDraw(Canvas c) {
                    if(!first)return;
                    float x=walk<0?getWidth()*.21f:stickX,y=walk<0?getHeight()*.73f:stickY;
                    p.setColor(0x4212171c);p.setStyle(Paint.Style.FILL);
                    c.drawCircle(x,y,dp(43),p);
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1));p.setColor(0x99ffffff);
                    c.drawCircle(x,y,dp(43),p);
                    p.setStyle(Paint.Style.FILL);p.setColor(accent);
                    c.drawCircle(x+strafe*dp(33),y-forward*dp(33),dp(13),p);
                    if(reticle){
                        float cx=getWidth()/2f,cy=getHeight()/2f;
                        p.setColor(0x99000000);c.drawCircle(cx,cy,dp(3),p);
                        p.setColor(accent);c.drawCircle(cx,cy,dp(2),p);
                    }
                }
            };
            pinch=new ScaleGestureDetector(Home.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                public boolean onScale(ScaleGestureDetector d) {
                    zoom=Math.max(.55f,Math.min(6f,zoom*d.getScaleFactor()));
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
            setEGLContextClientVersion(3);
            setEGLConfigChooser(8,8,8,0,16,0);
            input[17]=prefs.getBoolean("shadows",true)?1:0;
            input[18]=prefs.getBoolean("debris",true)?1:0;
            setRenderer(this);
        }
        protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            resize(w,h);
        }
        void configure(){
            enhanced=prefs.getBoolean("enhanced",true);
            aim=prefs.getBoolean("aim",true);goals=prefs.getBoolean("objective",true);debug=prefs.getBoolean("stats",false);
            resolution=prefs.getInt("resolution",0);
            resize(getWidth(),getHeight());
            queueEvent(()->{
                input[17]=prefs.getBoolean("shadows",true)?1:0;
                input[18]=prefs.getBoolean("debris",true)?1:0;
            });
            requestRender();
        }
        void resize(int w,int h){
            if(w<=0 || h<=0)return;
            float scale=resolution==0?Math.min(1f,810f/h):new float[]{1,.5f,.67f,.8f,1}[resolution];
            getHolder().setFixedSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
        }
        void use(float u,float v) {
            strike=SystemClock.uptimeMillis();
            hud.invalidate();
            step(null,new float[]{yaw,pitch,zoom,u,v,first?1:0,tool});
        }
        void releaseInput() {
            walk=look=-1; forward=strafe=0; low=false;jump.set(false);hud.invalidate();
        }
        void reset() {
            releaseInput();
            yaw=first?0:-.65f;pitch=first?-.12f:.35f;zoom=1.87f;
            spawn.set(true);
        }
        void check(String err) {
            if(err==null)return;
            failed=true;
            runOnUiThread(()->{if(board==this){menu();error(new IOException(err));}});
        }
        public void onSurfaceCreated(GL10 gl,EGLConfig config) {
            log("GPU enhanced="+enhanced+" "+GLES30.glGetString(GLES30.GL_RENDERER)+" "+GLES30.glGetString(GLES30.GL_VERSION));
            check(render(0,0,input,0,true));
            sample=previous=windowStart=SystemClock.elapsedRealtimeNanos();frames=windowFrames=0;sum=sum2=0;
        }
        public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;}
        public void onDrawFrame(GL10 gl) {
            if(failed)return;
            long now=SystemClock.elapsedRealtimeNanos();
            int current=state;
            if(resetTiming || current!=0){
                previous=sample=windowStart=now;frames=windowFrames=0;sum=sum2=0;resetTiming=false;
            }
            input[19]=current;
            input[13]=enhanced?1:0;input[10]=tool;input[12]=sky;
            input[11]=Math.max(0,1-(SystemClock.uptimeMillis()-strike)/280f);
            input[0]=yaw;input[1]=pitch;input[2]=zoom;input[3]=first?1:0;
            input[4]=forward;input[5]=strafe;input[6]=jump.getAndSet(false)?1:0;input[8]=low?1:0;input[9]=flash?1:0;input[7]=spawn.getAndSet(false)?1:0;
            if(current==2){
                input[0]=studio.yaw;input[1]=studio.pitch;input[2]=studio.zoom;
                input[20]=studio.panX;input[21]=studio.panY;
            }
            check(render(width,height,input,(now-previous)*1e-9f,false));
            if(current!=0)return;
            {
                double ms=(now-previous)/1e6;
                sum+=ms;sum2+=ms*ms;windowFrames++;
                if(now-windowStart>=500000000L){
                    double mean=sum/windowFrames;
                    double jitter=Math.sqrt(Math.max(0,sum2/windowFrames-mean*mean));
                    String report=String.format(Locale.ROOT,"%.0f FPS   %d×%d\nКадр %.1f мс\nДжиттер %.1f мс",1000/mean,width,height,mean,jitter);
                    if(debug)runOnUiThread(()->{if(board==this && state==0 && debug){stats.setText(report);stats.setVisibility(View.VISIBLE);}});
                    meanMs=mean;jitterMs=jitter;
                    windowFrames=0;sum=sum2=0;windowStart=now;
                }
            }
            previous=now;frames++;
            if(now-sample>2000000000L) {
                log("FPS="+Math.round(frames*1e9/(now-sample))+" "+width+"x"+height+" firstPerson="+first+String.format(Locale.ROOT," frameMs=%.2f jitterMs=%.2f",meanMs,jitterMs));
                sample=now;frames=0;
            }
        }
        public boolean onTouchEvent(MotionEvent e) {
            if(state!=0)return state==2?studio.touch(e):true;
            if(!first) pinch.onTouchEvent(e);
            int action=e.getActionMasked(),k=e.getActionIndex(),id=e.getPointerId(k);
            float x=e.getX(k),y=e.getY(k),size=Math.max(1,Math.min(getWidth(),getHeight()));
            if(action==MotionEvent.ACTION_CANCEL) {releaseInput();return true;}
            if(action==MotionEvent.ACTION_DOWN) multi=false;
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN) {
                if(first && x<getWidth()*.26f && walk<0) {
                    walk=id;stickX=x;stickY=y;hud.invalidate();
                } else if(look<0) {
                    look=id;downX=x;downY=y;baseYaw=yaw;basePitch=pitch;moved=false;
                } else multi=true;
            } else if(action==MotionEvent.ACTION_MOVE) {
                int i=e.findPointerIndex(walk);
                if(i>=0) {
                    float dx=e.getX(i)-stickX,dy=stickY-e.getY(i);
                    float len=Math.max(dp(38),(float)Math.hypot(dx,dy));
                    strafe=dx/len;forward=dy/len;hud.invalidate();
                }
                i=e.findPointerIndex(look);
                if(i>=0 && !multi) {
                    float dx=e.getX(i)-downX,dy=e.getY(i)-downY;
                    if(Math.hypot(dx,dy)>slop)moved=true;
                    if(moved) {
                        yaw=baseYaw-dx*(first?2.4f:4f)/size;
                        pitch=Math.max(-1.56f,Math.min(1.56f,basePitch+dy*(first?2.2f:3f)/size));
                    }
                }
            } else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP) {
                if(id==walk) {walk=-1;forward=strafe=0;hud.invalidate();}
                if(id==look) {
                    look=-1;
                    if(!multi && !moved && Math.hypot(x-downX,y-downY)<=slop) {
                        use((2*x-getWidth())/size,(getHeight()-2*y)/size);
                    }
                }
            }
            return true;
        }
    }
}
