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
    boolean active;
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
        journal=new File(getFilesDir(),"beta.log");
        log("openTD 0.4.0-beta.1 / Android API "+Build.VERSION.SDK_INT+" / "+Build.SUPPORTED_ABIS[0]);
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
    void menu() {
        if(board!=null) { board.removeCallbacks(clock); board.onPause(); }
        board=null;
        run(null,null,null,null,0);
        layout();
        label("openTD   /   BETA 04   /   GLES 3",15,MINT);
        label("Мои сценарии",30,Color.WHITE);
        button("＋  Импорт ZIP",v->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        button("Сохранить журнал",v->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"openTD.log"),2));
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
            button("▶  Запустить",v->play(f,asset));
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
    void play(File f,String asset) {
        try(InputStream in=source(f,asset)) {
            Mod m=new Mod(in);
            log("start vox="+m.vox.length+" lua="+m.lua.length);
            board=new Board();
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
        if(m!=null || touch!=null) {
            log("scene "+board.frame[0]+"x"+board.frame[1]+"x"+board.frame[2]+" tool="+board.tool+" removed="+board.frame[3]);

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
        final int[] frame=new int[4];
        final float[] input=new float[10];
        final int slop=ViewConfiguration.get(Home.this).getScaledTouchSlop();
        final ScaleGestureDetector pinch;
        final View hud;
        volatile float yaw=0,pitch=-.29f,zoom=1.87f,forward,strafe;
        int tool=1;
        long strike;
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
                    float t=Math.min(1,(SystemClock.uptimeMillis()-strike)/260f);
                    if(t<1) postInvalidateOnAnimation();
                    c.save();
                    c.translate(getWidth()*.84f,getHeight());
                    float scale=getHeight()/360f;
                    c.scale(scale,scale);
                    c.rotate(-26-24*(float)Math.sin(t*Math.PI));
                    p.setColor(0xff352a26);
                    c.drawRect(-10,-142,10,20,p);
                    p.setColor(0xff966039);
                    c.drawRect(-9,-142,3,20,p);
                    int span=tool==2?40:tool==1?34:52;
                    int depth=tool==0?13:35;
                    p.setColor(0xff233140);
                    c.drawRect(-span,-150,span,-150+depth,p);
                    p.setColor(0xff586778);
                    c.drawRect(-span,-150,span,-145,p);
                    p.setColor(tool==1?0xffef9c30:0xff8c9ca6);
                    c.drawRect(-span+5,-145,span-8,-150+depth-4,p);
                    if(tool==1) {
                        p.setColor(0xff374659);
                        c.drawRect(-74,-138,-34,-128,p);
                        p.setColor(0xffa4afbd);
                        for(int i=0;i<5;i++) c.drawRect(-72+i*7,-139,-69+i*7,-127,p);
                    }
                    c.restore();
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
            yaw=first?0:-.65f;pitch=first?-.29f:.35f;zoom=1.87f;
            spawn.set(true);
        }
        void check(String err) {
            if(err==null)return;
            failed=true;
            runOnUiThread(()->{if(board==this){menu();error(new IOException(err));}});
        }
        public void onSurfaceCreated(GL10 gl,EGLConfig config) {
            log("GPU "+GLES30.glGetString(GLES30.GL_RENDERER)+" "+GLES30.glGetString(GLES30.GL_VERSION));
            check(render(0,0,input,0,true));
            sample=previous=SystemClock.elapsedRealtimeNanos();frames=0;
        }
        public void onSurfaceChanged(GL10 gl,int w,int h){width=w;height=h;}
        public void onDrawFrame(GL10 gl) {
            if(failed)return;
            long now=SystemClock.elapsedRealtimeNanos();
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
