// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.Xml;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Home extends Activity {
    static { System.loadLibrary("opentd"); }
    native byte[] run(byte[] vox, byte[] lua, int[] frame, float[] touch, double dt);
    native void render(int[] pixels,int w,int h,float yaw,float pitch,float zoom,boolean quality);
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final int BG=0xff101923, MINT=0xff73ebc2, SOFT=0xffb5c8dc;
    LinearLayout page;
    TextView status;
    Board board;
    File journal;
    boolean active;
    long last;

    int dp(int v) { return Math.round(v*getResources().getDisplayMetrics().density); }
    void log(String s) {
        if(journal.length()>131072) journal.delete();
        try(FileWriter out=new FileWriter(journal,true)) {
            out.write(new Date()+" "+s.replace('\n',' ')+"\n");
        } catch(IOException ignored) {}
    }
    public void onCreate(Bundle b) {
        super.onCreate(b);
        journal=new File(getFilesDir(),"beta.log");
        log("openTD 0.2 beta / Android API "+Build.VERSION.SDK_INT+" / "+Build.SUPPORTED_ABIS[0]);
        menu();
    }
    void layout(boolean scroll) {
        page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20),dp(16),dp(20),dp(16));
        page.setBackgroundColor(BG);
        if(scroll) {
            ScrollView view=new ScrollView(this);
            view.setBackgroundColor(BG);
            view.addView(page);
            setContentView(view);
        } else setContentView(page);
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
    void menu() {
        if(board!=null) board.removeCallbacks(clock);
        board=null;
        run(null,null,null,null,0);
        layout(true);
        label("openTD   /   BETA 02   /   3D",15,MINT);
        label("Мои сценарии",30,Color.WHITE);
        button("＋  Импорт ZIP",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        button("Сохранить журнал",v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"openTD.log"),2));
        status=label("Файлы остаются на устройстве",14,SOFT);
        card(null);
        File[] files=getFilesDir().listFiles((dir,name)->name.endsWith(".zip"));
        if(files!=null) for(File f:files) card(f);
    }
    InputStream source(File f)throws IOException {
        return f==null?getAssets().open("beacon.zip"):new FileInputStream(f);
    }
    void card(File f) {
        try(InputStream in=source(f)) {
            Mod m=new Mod(in);
            label(m.name,22,Color.WHITE);
            label(m.author+"  /  "+(f==null?"Встроенный":"Локальный")+"\n"+m.desc,15,SOFT);
            button("▶  Запустить",v->play(f));
        } catch(Exception e) { error(e); }
        if(f!=null) button("Удалить",v->new AlertDialog.Builder(this).setMessage("Удалить этот мод?")
            .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,i)->{f.delete();menu();}).show());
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
            if(request==1) {
                try(InputStream in=getContentResolver().openInputStream(data.getData())) {
                    byte[] zip=read(in,4<<20);
                    new Mod(new ByteArrayInputStream(zip));
                    File dest=new File(getFilesDir(),UUID.randomUUID()+".zip");
                    try(FileOutputStream file=new FileOutputStream(dest)) { file.write(zip); }
                    log("ZIP imported "+zip.length);
                    menu();
                }
            } else if(request==2) {
                try(OutputStream out=getContentResolver().openOutputStream(data.getData());
                    InputStream in=new FileInputStream(journal)) {out.write(read(in,1<<20));}
                status.setText("Журнал сохранён");
            }
        } catch(Exception e) { error(e); }
    }
    static class Mod {
        String name,author,desc;
        byte[] vox,lua=new byte[0];
        static String field(Properties p,String key,String fallback) {
            String s=p.getProperty(key,fallback);
            return s.substring(0,Math.min(300,s.length()));
        }
        Mod(InputStream in)throws Exception {
            Map<String,byte[]> files=new HashMap<>();
            int budget=4<<20,count=0;
            try(ZipInputStream zip=new ZipInputStream(in)) {
                for(ZipEntry e;(e=zip.getNextEntry())!=null;) {
                    String path=e.getName();
                    if(++count>128 || path.contains("..") || path.startsWith("/") || path.contains("\\")
                       || path.length()>240 || files.containsKey(path)) throw new IOException("ZIP: имя или число файлов");
                    byte[] body=read(zip,budget);
                    budget-=body.length;
                    files.put(path,body);
                }
            }
            if(!files.containsKey("main.xml")) throw new IOException("Нужен main.xml в корне ZIP");
            Properties p=new Properties();
            byte[] info=files.get("info.txt");
            if(info!=null && info.length<=16384) p.load(new StringReader(new String(info,UTF_8)));
            name=field(p,"name","Без названия");
            author=field(p,"author","Автор неизвестен");
            desc=field(p,"description","Без описания");
            byte[] xml=files.get("main.xml");
            if(xml.length>65536 || new String(xml,UTF_8).contains("<!")) throw new IOException("XML: размер или декларация");
            XmlPullParser x=Xml.newPullParser();
            x.setInput(new StringReader(new String(xml,UTF_8)));
            boolean script=false;
            while(x.next()!=XmlPullParser.END_DOCUMENT) {
                if(x.getEventType()!=XmlPullParser.START_TAG) continue;
                String tag=x.getName();
                if(x.getDepth()==1 && tag.equals("scene")) continue;
                String path=x.getAttributeValue(null,"file");
                if(x.getDepth()!=2 || path==null || !path.startsWith("MOD/") || !files.containsKey(path.substring(4)))
                    throw new IOException("XML: неизвестный узел или файл "+tag);
                byte[] body=files.get(path.substring(4));
                if(tag.equals("vox") && vox==null) vox=body;
                else if(tag.equals("script") && !script && body.length<=65536) {lua=body;script=true;}
                else throw new IOException("XML: поддерживается один vox и один script");
            }
            if(vox==null) throw new IOException("Нет vox");
        }
    }
    void play(File f) {
        try(InputStream in=source(f)) {
            Mod m=new Mod(in);
            log("start vox="+m.vox.length+" lua="+m.lua.length);
            layout(false);
            TextView heading=label(m.name+"    ·    ↺ Сброс вида",16,MINT);
            heading.setSingleLine(true);
            heading.setOnClickListener(v->board.reset());
            status=label("",16,Color.WHITE);
            status.setMaxLines(2);
            board=new Board();
            page.addView(board,new LinearLayout.LayoutParams(-1,0,1));
            label("Жест — поворот   •   Щипок — зум   •   Тап — убрать",12,SOFT);
            button("←  К модам",v->menu());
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
        if(!text.contentEquals(status.getText())) status.setText(text);
        if(m!=null || touch!=null) {
            log("scene "+board.frame[0]+"x"+board.frame[1]+"x"+board.frame[2]+" removed="+board.frame[3]);
            board.requestFrame(true);
        }
    }
    final Runnable clock=new Runnable() {
        public void run() {
            if(board==null || !active) return;
            step(null,null);
            if(board!=null) board.postDelayed(this,100);
        }
    };
    public void onPause() {active=false;if(board!=null)board.removeCallbacks(clock);super.onPause();}
    public void onResume() {super.onResume();active=true;if(board!=null)board.post(clock);}
    public void onBackPressed() {if(board!=null) menu();else super.onBackPressed();}
    protected void onDestroy() {if(board!=null)run(null,null,null,null,0);worker.shutdown();super.onDestroy();}
    class Board extends View {
        final int[] frame=new int[4];
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final int slop=ViewConfiguration.get(Home.this).getScaledTouchSlop();
        final ScaleGestureDetector pinch;
        Bitmap image;
        float yaw=-.65f,pitch=.35f,zoom=1.87f,downX,downY,baseYaw,basePitch;
        boolean moved,multi,busy,pending,quality,reported;
        int detail=300;
        Board() {
            super(Home.this);
            pinch=new ScaleGestureDetector(Home.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                public boolean onScale(ScaleGestureDetector d) {
                    zoom=Math.max(.55f,Math.min(6f,zoom*d.getScaleFactor()));
                    requestFrame(false);
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
        }
        void reset() {
            yaw=-.65f; pitch=.35f; zoom=1.87f;
            requestFrame(true);
        }
        protected void onSizeChanged(int w,int h,int oldW,int oldH) {
            requestFrame(true);
        }
        // Coalesce motion events. Keep only the most recent pending view.
        void requestFrame(boolean full) {
            if(board!=this || getWidth()==0 || getHeight()==0 || worker.isShutdown()) return;
            if(busy) {pending=true;quality=full;return;}
            busy=true;
            float factor=Math.min(1f,(full?740f:detail)/Math.max(getWidth(),getHeight()));
            int w=Math.max(1,Math.round(getWidth()*factor));
            int h=Math.max(1,Math.round(getHeight()*factor));
            float a=yaw,b=pitch,s=zoom;
            worker.execute(()->{
                long start=SystemClock.elapsedRealtime();
                int[] pixels=new int[w*h];
                render(pixels,w,h,a,b,s,full);
                Bitmap result=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
                long elapsed=SystemClock.elapsedRealtime()-start;
                runOnUiThread(()->{
                    busy=false;
                    if(board!=this || worker.isShutdown()) return;
                    if(!full) detail=Math.max(160,Math.min(420,detail+(elapsed>32?-32:elapsed<17?16:0)));
                    if(!pending || !full) {
                        image=result;
                        invalidate();
                    }
                    if(full && !reported) {
                        log("3D CPU "+w+"x"+h+" first frame ms="+elapsed);
                        reported=true;
                    }
                    if(pending) {pending=false;requestFrame(quality);}
                });
            });
        }
        protected void onDraw(Canvas c) {
            if(image!=null) c.drawBitmap(image,null,new Rect(0,0,getWidth(),getHeight()),paint);
        }
        public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            float x=e.getX(),y=e.getY();
            float size=Math.max(1,Math.min(getWidth(),getHeight()));
            switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX=x;downY=y;baseYaw=yaw;basePitch=pitch;
                    moved=multi=false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    multi=true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if(multi) break;
                    if(Math.hypot(x-downX,y-downY)>slop) moved=true;
                    if(moved) {
                        yaw=baseYaw-(x-downX)*4/size;
                        pitch=Math.max(-1.56f,Math.min(1.56f,basePitch+(y-downY)*3/size));
                        requestFrame(false);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if(!multi && !moved && image!=null && Math.hypot(x-downX,y-downY)<=slop) {
                        step(null,new float[]{yaw,pitch,zoom,(2*x-getWidth())/size,(getHeight()-2*y)/size});
                        break;
                    }
                    log("camera yaw="+yaw+" pitch="+pitch+" zoom="+zoom+" preview="+detail);
                    requestFrame(true);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    requestFrame(true);
                    break;
            }
            return true;
        }
    }
}
