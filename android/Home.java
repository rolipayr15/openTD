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
    native byte[] run(byte[] vox, byte[] lua, int[] frame, float[] touch, double dt);
    native String render(int w,int h,float[] input,float dt,boolean init);
    static final int BG=0xff101923, MINT=0xff73ebc2, SOFT=0xffb5c8dc;
    LinearLayout page;
    TextView status;
    Board board;
    File journal;
    boolean active, enhanced;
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
        journal=new File(getFilesDir(),"beta.log");
        log("openTD 0.7.0-beta.1 / Android API "+Build.VERSION.SDK_INT+" / "+Build.SUPPORTED_ABIS[0]);
        menu();
    }
    void layout() {
        page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20),dp(16),dp(20),dp(16));
        page.setBackgroundColor(BG);
        ScrollView view=new ScrollView(this);
        view.setBackgroundColor(BG);
        view.addView(page);
        setContentView(view);
    }
    TextView label(String text,int size,int color) {
        TextView t=new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0,dp(6),0,dp(6));
        page.addView(t);
        return t;
    }
    void button(String text,View.OnClickListener action) {
        Button b=new Button(this);
        b.setAllCaps(false); b.setText(text);
        b.setTextColor(MINT); b.setBackgroundColor(0xff203342);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(8); page.addView(b,lp);
    }
    String graphicsLabel() {
        return enhanced?"Графика  ·  Отражения и свечение":"Графика  ·  Без постобработки";
    }
    void menu() {
        if(board!=null) { board.removeCallbacks(clock); board.onPause(); }
        board=null;
        run(null,null,null,null,0);
        layout();
        label("openTD   /   BETA 07   /   GLES 3",15,MINT);
        label("Мои сценарии",30,Color.WHITE);
        button("＋  Импорт ZIP",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        button("＋  Найти моды в папке",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),3));
        button("Сохранить журнал",v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"openTD.log"),2));
        button(graphicsLabel(),v->{
            enhanced=!enhanced;
            getPreferences(MODE_PRIVATE).edit().putBoolean("enhanced",enhanced).apply();
            ((Button)v).setText(graphicsLabel());
        });
        status=label("Файлы остаются на устройстве",14,SOFT);
        card(null,"bridge.zip");
        card(null,"beacon.zip");
        File[] files=getFilesDir().listFiles((dir,name)->name.endsWith(".zip"));
        if(files!=null) for(File f:files) card(f,null);
    }
    InputStream source(File f,String asset)throws IOException {
        return f==null?getAssets().open(asset):new FileInputStream(f);
    }
    void card(File f,String asset) {
        try(InputStream in=source(f,asset)) {
            Mod m=new Mod(in);
            label(m.name,22,Color.WHITE);
            label(m.author+"  /  "+(f==null?"Встроенный":"Локальный")+"\n"+m.desc,15,SOFT);
            if(m.vox!=null){
                button("▶  Запустить",v->play(f,asset));
                button("Настроить сцену",v->settings(f==null?asset:f.getName()));
            } else if(f!=null) {
                boolean on=enabled().contains(f.getName());
                button(on?"Скрипт включён  ·  Отключить":"Включить для всех сцен",v->toggle(f,!on));
            }
        } catch(Exception e) { error(e); }
        if(f!=null) button("Удалить",v->new AlertDialog.Builder(this).setMessage("Удалить этот мод?")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,i)->{if(f.delete())toggle(f,false);}).show());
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
                status.setText("Журнал сохранён");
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
        new AlertDialog.Builder(this).setTitle("Найдено "+names.length+"  ·  EXE и библиотеки пропущены: "+c.programs)
            .setMultiChoiceItems(names,checked,(d,i,on)->checked[i]=on)
            .setNegativeButton("Отмена",null).setPositiveButton("Далее",(d,i)->{
                List<String> chosen=new ArrayList<>();
                for(int k=0;k<checked.length;k++)if(checked[k])chosen.add(choices.get(k));
                if(chosen.isEmpty() || chosen.size()>32){status.setText("Выбери от 1 до 32 модов");return;}
                new AlertDialog.Builder(this).setTitle("Импорт модов · "+chosen.size())
                    .setMessage("Я подтверждаю, что имею право использовать выбранные файлы в openTD.\n\nИмпортируйте только доверенные моды. Скопируются данные сцен и скрипты. Исполняемые файлы ПК не запускаются. Поддержка Lua и XML частичная.")
                    .setNegativeButton("Отмена",null)
                    .setPositiveButton("Подтверждаю",(a,b)->importMods(c,chosen)).show();
            }).show();
    }
    void importMods(Catalog c,List<String> paths) {
        if(scanning)return;
        scanning=true;
        status.setText("Импорт…");
        new Thread(()->{
            StringBuilder errors=new StringBuilder();
            int ok=0,budget=32<<20;
            for(String path:paths)try{
                Mod m=new Mod(c,path);
                byte[] zip=Catalog.pack(m.info,m.vox,m.lua);
                if(zip.length>budget)throw new IOException("Лимит одного импорта 32 МиБ");
                budget-=zip.length;
                saveMod(zip);
                ok++;
            } catch(Exception e){
                errors.append(path).append(" — ").append(e.getMessage()).append('\n');
            }
            String result="Импортировано "+ok+" из "+paths.size();
            log(result);
            runOnUiThread(()->{
                scanning=false;
                if(isDestroyed() || isFinishing() || board!=null)return;
                menu();status.setText(result);
                if(errors.length()>0)new AlertDialog.Builder(this).setTitle(result)
                    .setMessage(errors.toString()).setPositiveButton("Закрыть",null).show();
            });
        },"openTD-import").start();
    }
    void saveMod(byte[] zip)throws IOException {
        File tmp=File.createTempFile("import",".tmp",getFilesDir());
        try {
            try(FileOutputStream file=new FileOutputStream(tmp)){file.write(zip);}
            if(!tmp.renameTo(new File(getFilesDir(),UUID.randomUUID()+".zip")))throw new IOException("Ошибка записи");
        } finally {tmp.delete();}
        log("ZIP imported "+zip.length);
    }
    static class Mod {
        String name,author,desc;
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
    void toggle(File file,boolean on){
        Set<String> active=enabled();
        if(on)active.add(file.getName());else active.remove(file.getName());
        if(active.size()>8){status.setText("До 8 активных скриптов");return;}
        getPreferences(MODE_PRIVATE).edit().putStringSet("addons",active).apply();
        menu();
    }
    void settings(String key){
        SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(4),dp(20),dp(4));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(box);
        String[] names={"Солнце","Дымка","Гравитация"};
        SeekBar[] bars=new SeekBar[3];
        for(int i=0;i<bars.length;i++){
            TextView label=new TextView(this);
            box.addView(label);
            SeekBar bar=bars[i]=new SeekBar(this);
            bar.setMax(175);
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
        new AlertDialog.Builder(this).setTitle("Множители сцены").setView(scroll)
            .setNegativeButton("Отмена",null)
            .setNeutralButton("Сброс",(d,j)->{
                SharedPreferences.Editor e=prefs.edit();
                for(int i=0;i<3;i++)e.remove(key+i);
                e.apply();
            }).setPositiveButton("Сохранить",(d,j)->{
                SharedPreferences.Editor e=prefs.edit();
                for(int i=0;i<3;i++)e.putInt(key+i,25+bars[i].getProgress());
                e.apply();
            }).show();
    }
    void play(File f,String asset) {
        try(InputStream in=source(f,asset)) {
            Mod m=new Mod(in);
            ByteArrayOutputStream scripts=new ByteArrayOutputStream();
            scripts.write(m.lua);
            for(String file:enabled())try(InputStream src=new FileInputStream(new File(getFilesDir(),file))){
                Mod add=new Mod(src);
                scripts.write(0);
                scripts.write(add.lua);
                log("addon "+add.name);
            }
            m.lua=scripts.toByteArray();
            log("start vox="+m.vox.length+" lua="+m.lua.length);
            board=new Board();
            String key=f==null?asset:f.getName();
            for(int i=0;i<3;i++)board.input[14+i]=getPreferences(MODE_PRIVATE).getInt(key+i,100)/100f;
            FrameLayout viewport=new FrameLayout(this);
            viewport.setMotionEventSplittingEnabled(true);
            viewport.addView(board);
            viewport.addView(board.hud);
            LinearLayout top=new LinearLayout(this);
            top.setBackgroundColor(0xa6101923);
            viewport.addView(top,new FrameLayout.LayoutParams(-1,dp(42),Gravity.TOP));
            control(top,"← Моды",v->menu());
            status=new TextView(this);
            status.setGravity(Gravity.CENTER);
            status.setTextColor(Color.WHITE);
            status.setTextSize(13);
            status.setMaxLines(2);
            top.addView(status,new LinearLayout.LayoutParams(0,-1,1));
            String[] skies={"День","Закат","Ночь","Цикл"};
            control(top,skies[0],v->{
                board.sky=(board.sky+1)%skies.length;
                ((Button)v).setText(skies[board.sky]);
                log("sky="+board.sky);
            });
            control(top,"Свет",v->{
                board.flash=!board.flash;
                ((Button)v).setText(board.flash?"Свет ✓":"Свет");
            });
            control(top,"Сброс",v->board.reset());
            LinearLayout bar=new LinearLayout(this);
            bar.setMotionEventSplittingEnabled(true);
            FrameLayout.LayoutParams dock=new FrameLayout.LayoutParams(-2,dp(50),Gravity.BOTTOM|Gravity.RIGHT);
            dock.setMargins(0,0,dp(10),dp(10));
            viewport.addView(bar,dock);
            String[] names={"Кирка","Бур","Молот"};
            control(bar,"Бур ↻",v->{
                board.tool=(board.tool+1)%3;
                ((Button)v).setText(names[board.tool]+" ↻");
                board.hud.invalidate();
            });
            control(bar,"Удар",v->board.use(0,0));
            Button low=control(bar,"Присесть",null);
            low.setOnTouchListener((v,e)->{
                boolean hold=e.getActionMasked()==MotionEvent.ACTION_DOWN || e.getActionMasked()==MotionEvent.ACTION_MOVE;
                if(board!=null && board.low!=hold) {
                    board.low=hold;
                    log("crouch="+hold);
                }
                v.setBackgroundColor(hold?0xe3367060:0xd5102431);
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
            control(top,"Орбита",v->{
                board.first=!board.first;
                board.reset();
                ((Button)v).setText(board.first?"Орбита":"Игрок");
                low.setVisibility(board.first?View.VISIBLE:View.GONE);
                jump.setVisibility(low.getVisibility());
                log("firstPerson="+board.first);
            });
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
        String text=new String(reply,UTF_8);
        if(!text.contentEquals(status.getText())) {
            status.setText(text);
            if(board.frame[3]>0) log("objective changed removed="+board.frame[3]);
        }
        if(board.frame[7]!=board.lastImpact || board.frame[5]==0 && board.inMotion) {
            log("physics bodies="+board.frame[6]+" impacts="+board.frame[7]+" peakSpinMilliRad="+board.frame[8]
                +" moving="+board.frame[5]+" culled="+board.frame[9]);
            board.lastImpact=board.frame[7];
        }
        board.inMotion=board.frame[5]>0;
        if(m!=null || touch!=null) {
            log("scene "+board.frame[0]+"x"+board.frame[1]+"x"+board.frame[2]+" tool="+board.tool+" removed="+board.frame[3]+" faces="+board.frame[4]+" falling="+board.frame[5]+" stepMs="+(SystemClock.uptimeMillis()-now));

        }
    }
    final Runnable clock=new Runnable() {
        public void run() {
            if(board==null || !active) return;
            step(null,null);
            if(board!=null) board.postDelayed(this,100);
        }
    };
    Button control(LinearLayout row,String text,View.OnClickListener action) {
        Button b=new Button(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(MINT);
        b.setTextSize(13);
        b.setPadding(dp(3),0,dp(3),0);
        b.setBackgroundColor(0xd5102431);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(82),-1);
        lp.leftMargin=dp(2);
        row.addView(b,lp);
        return b;
    }
    public void onPause() {
        active=false;
        if(board!=null) { board.removeCallbacks(clock);board.releaseInput();board.onPause(); }
        super.onPause();
    }
    public void onResume() {
        super.onResume();active=true;
        if(board!=null) {board.onResume();board.post(clock);}
    }
    public void onBackPressed() {if(board!=null) menu();else super.onBackPressed();}
    protected void onDestroy() {
        if(board!=null) { board.removeCallbacks(clock);board=null;run(null,null,null,null,0); }
        super.onDestroy();
    }
    class Board extends GLSurfaceView implements GLSurfaceView.Renderer {
        int lastImpact;
        boolean inMotion;
        final int[] frame=new int[10];
        final float[] input=new float[17];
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
        Board() {
            super(Home.this);
            hud=new View(Home.this) {
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                protected void onDraw(Canvas c) {
                    if(!first)return;
                    float x=walk<0?getWidth()*.21f:stickX,y=walk<0?getHeight()*.73f:stickY;
                    p.setColor(0x55ffffff);
                    c.drawCircle(x,y,dp(43),p);
                    p.setColor(MINT);
                    c.drawCircle(x+strafe*dp(33),y-forward*dp(33),dp(13),p);
                    c.drawCircle(getWidth()/2f,getHeight()/2f,dp(2),p);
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
            setRenderer(this);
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
            sample=previous=SystemClock.elapsedRealtimeNanos();frames=0;
        }
        public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;}
        public void onDrawFrame(GL10 gl) {
            if(failed)return;
            long now=SystemClock.elapsedRealtimeNanos();
            input[13]=enhanced?1:0;input[10]=tool;input[12]=sky;
            input[11]=Math.max(0,1-(SystemClock.uptimeMillis()-strike)/280f);
            input[0]=yaw;input[1]=pitch;input[2]=zoom;input[3]=first?1:0;
            input[4]=forward;input[5]=strafe;input[6]=jump.getAndSet(false)?1:0;input[8]=low?1:0;input[9]=flash?1:0;input[7]=spawn.getAndSet(false)?1:0;
            check(render(width,height,input,(now-previous)*1e-9f,false));
            previous=now;frames++;
            if(now-sample>5000000000L) {
                log("FPS="+Math.round(frames*1e9/(now-sample))+" "+width+"x"+height+" firstPerson="+first);
                sample=now;frames=0;
            }
        }
        public boolean onTouchEvent(MotionEvent e) {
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
