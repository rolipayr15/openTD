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
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;
import static java.nio.charset.StandardCharsets.UTF_8;

public class Home extends Activity {
    static { System.loadLibrary("opentd"); }
    native byte[] run(byte[] vox, byte[] lua, int[] frame, int y, int z, double dt);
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
        log("openTD 0.1 beta / Android API "+Build.VERSION.SDK_INT+" / "+Build.SUPPORTED_ABIS[0]);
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
        run(null,null,null,0,0,0);
        layout(true);
        label("openTD   /   BETA 01",15,MINT);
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
            label(m.name,20,MINT).setSingleLine(true);
            status=label("",16,Color.WHITE);
            status.setMaxLines(2);
            board=new Board();
            page.addView(board,new LinearLayout.LayoutParams(-1,0,1));
            button("←  К модам",v->menu());
            last=SystemClock.uptimeMillis();
            step(m,-1,-1);
            if(board!=null) board.postDelayed(clock,100);
        } catch(Exception e) { menu();error(e); }
    }
    void step(Mod m,int y,int z) {
        long now=SystemClock.uptimeMillis();
        byte[] reply=run(m==null?null:m.vox,m==null?null:m.lua,board.frame,y,z,Math.min(.25,(now-last)/1000.0));
        last=now;
        if(reply.length>0 && reply[0]==0) {
            menu(); error(new IOException(new String(reply,1,reply.length-1,UTF_8))); return;
        }
        String text=new String(reply,UTF_8);
        if(!text.contentEquals(status.getText())) status.setText(text);
        if(m!=null || y>=0) {
            log("scene "+board.frame[0]+"x"+board.frame[1]+" removed="+board.frame[2]);
            board.invalidate();
        }
    }
    final Runnable clock=new Runnable() {
        public void run() {
            if(board==null || !active) return;
            step(null,-1,-1);
            if(board!=null) board.postDelayed(this,100);
        }
    };
    public void onPause() {active=false;if(board!=null)board.removeCallbacks(clock);super.onPause();}
    public void onResume() {super.onResume();active=true;if(board!=null)board.post(clock);}
    public void onBackPressed() {if(board!=null) menu();else super.onBackPressed();}
    protected void onDestroy() {if(board!=null)run(null,null,null,0,0,0);super.onDestroy();}
    class Board extends View {
        final int[] frame=new int[3+96*96];
        final int[] colors={0,0xffeee6ce,0xfffc775e,0xffffda69,0xff54748d,0xff8be1ee};
        final Paint paint=new Paint();
        float left,top,unit;
        Board() {super(Home.this);}
        protected void onDraw(Canvas c) {
            int w=frame[0],h=frame[1];
            if(w==0)return;
            unit=Math.min(getWidth()/(w+2f),getHeight()/(h+2f));
            left=(getWidth()-unit*w)/2; top=(getHeight()-unit*h)/2;
            for(int j=0;j<h;j++) for(int i=0;i<w;i++) {
                int v=frame[3+j*w+i];
                if(v==0)continue;
                int id=v%256;
                paint.setColor(id<colors.length?colors[id]:Color.HSVToColor(new float[]{id*137%360,.6f,.95f}));
                paint.setAlpha(Math.max(80,255-7*(v/256)));
                float x=left+i*unit,y=top+(h-1-j)*unit;
                c.drawRect(x,y,x+unit*.95f,y+unit*.95f,paint);
            }
        }
        public boolean onTouchEvent(MotionEvent e) {
            if(e.getAction()==MotionEvent.ACTION_DOWN && unit>0) {
                int i=(int)Math.floor((e.getX()-left)/unit),j=(int)Math.floor((e.getY()-top)/unit);
                if(i>=0 && i<frame[0] && j>=0 && j<frame[1]) step(null,i,frame[1]-1-j);
            }
            return true;
        }
    }
}
