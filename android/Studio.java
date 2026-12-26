// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;

final class Studio {
    final Home h;
    final Home.Board b;
    final FrameLayout root,overlay;
    final Home.Mod source;
    final String key;
    final SharedPreferences prefs;
    final int[] colors=new int[256];
    final ScaleGestureDetector pinch;
    volatile float yaw=-.55f,pitch=.57f,zoom=2,panX,panY;
    int mode=0,id=1,radius=0,gesture=0,tile;
    int[] visibility;
    boolean dirty,saving,multi,moved,ready;
    String title,author,file;
    LinearLayout panel;
    TextView tip;
    String screen="";
    Studio(Home owner,FrameLayout parent,Home.Mod scene,String identity){
        h=owner;b=h.board;root=parent;source=scene;
        prefs=h.getPreferences(0);
        key="editor/"+(identity.startsWith("shared-")?source.sourcePath:identity)+"/";
        title=prefs.getString(key+"title","");
        author=prefs.getString(key+"author","");
        file=prefs.getString(key+"file","");
        if(title.isEmpty() && source.edited && source.sourcePath.startsWith("openTD/maps/")){
            String[] path=source.sourcePath.split("/");
            if(path.length==4 && path[2].endsWith(".zip")){
                file=path[2];title=scene.name;author=scene.author;
            }
        }
        tile=prefs.getInt("paletteSize",40);
        overlay=new FrameLayout(h);overlay.setVisibility(View.GONE);
        root.addView(overlay,-1,-1);
        pinch=new ScaleGestureDetector(h,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScale(ScaleGestureDetector d){
                zoom=Math.max(.6f,Math.min(110f,zoom*d.getScaleFactor()));return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
    }
    int dp(int x){return h.dp(x);}
    LinearLayout column(){
        LinearLayout l=new LinearLayout(h);l.setOrientation(LinearLayout.VERTICAL);return l;
    }
    TextView text(String value,int size){
        TextView t=new TextView(h);t.setText(value);t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);t.setTextSize(size);t.setPadding(dp(6),dp(4),dp(6),dp(4));return t;
    }
    TextView button(LinearLayout row,String value,View.OnClickListener fn){
        TextView t=text(value,14);t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(h.pill(0xff28343d));t.setOnClickListener(fn);
        LinearLayout.LayoutParams lp=row.getOrientation()==LinearLayout.VERTICAL?
            new LinearLayout.LayoutParams(-1,dp(44)):new LinearLayout.LayoutParams(-2,dp(44));
        lp.setMargins(dp(2),dp(2),dp(2),dp(2));row.addView(t,lp);return t;
    }
    void modal(String name,String header){
        screen=name;overlay.removeAllViews();overlay.setVisibility(View.VISIBLE);
        overlay.setClickable(true);overlay.setBackgroundColor(0x94000000);
        ScrollView scroll=new ScrollView(h);scroll.setBackground(h.pill(0xf411171e));
        overlay.addView(scroll,new FrameLayout.LayoutParams(dp(Math.min(404,h.getResources().getConfiguration().screenWidthDp-24)),-2,Gravity.CENTER));
        panel=column();panel.setPadding(dp(12),dp(10),dp(12),dp(10));scroll.addView(panel);
        TextView title=text(header,20);title.setTypeface(Typeface.DEFAULT_BOLD);panel.addView(title);
    }
    void pause(){
        if(b.state==0){
            b.state=1;b.removeCallbacks(h.clock);b.releaseInput();
            visibility=new int[root.getChildCount()-1];
            for(int i=1;i<visibility.length;i++){
                View view=root.getChildAt(i);visibility[i]=view.getVisibility();view.setVisibility(View.GONE);
            }
        }
        b.state=1;
        b.setRenderMode(android.opengl.GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        b.requestRender();
        modal("pause","Пауза");
        button(panel,"Продолжить",v->resume());
        button(panel,"В меню",v->leave());
        button(panel,"Настройки",v->settings());
        button(panel,"Редактор карты"+(dirty?"  •":""),v->editor());
    }
    void resume(){
        overlay.setVisibility(View.GONE);
        for(int i=1;i<visibility.length;i++)root.getChildAt(i).setVisibility(visibility[i]);
        b.stats.setVisibility(View.GONE);
        b.state=0;b.resetTiming=true;
        b.setRenderMode(android.opengl.GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        h.last=SystemClock.uptimeMillis();b.removeCallbacks(h.clock);b.post(h.clock);
    }
    void leave(){
        if(!dirty){h.menu();return;}
        modal("exit","Есть несохранённые изменения");
        button(panel,"К редактору",v->editor());
        button(panel,"В меню без сохранения",v->h.menu());
    }
    void option(String title,String pref,boolean fallback){
        Switch sw=new Switch(h);sw.setText(title);sw.setTextColor(Color.WHITE);
        sw.setChecked(prefs.getBoolean(pref,fallback));
        sw.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean(pref,on).apply();b.configure();});
        panel.addView(sw,-1,dp(44));
    }
    void settings(){
        modal("settings","Настройки");
        String[] scales={"Авто","50%","67%","80%","100%"};
        button(panel,"Разрешение  ·  "+scales[b.resolution],v->{
            int n=(b.resolution+1)%scales.length;
            prefs.edit().putInt("resolution",n).apply();b.configure();
            ((TextView)v).setText("Разрешение  ·  "+scales[n]);
        });
        option("Отражения и свечение","enhanced",true);
        option("Динамические тени","shadows",true);
        option("Осколки","debris",true);option("Прицел","aim",true);
        option("Задание","objective",true);option("FPS и джиттер","stats",false);
        button(panel,"Назад",v->pause());
    }
    void editor(){
        if(!ready){
            if(h.paint(6,0,0,null,colors)<0){toast("Не удалось создать копию сцены");return;}
            if(colors[id]==0)for(int i=1;i<256;i++)if(colors[i]!=0){id=i;break;}
            ready=true;
        }
        b.state=2;b.setRenderMode(android.opengl.GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        screen="paint";overlay.removeAllViews();overlay.setClickable(false);
        overlay.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout top=h.dock(overlay,Gravity.TOP|Gravity.LEFT,4);
        button(top,"‹ Пауза",v->pause());
        button(top,"Отменить",v->history(4));button(top,"Повторить",v->history(5));
        LinearLayout save=h.dock(overlay,Gravity.TOP|Gravity.RIGHT,4);
        button(save,"Сохранить изменённую копию",v->saveForm());
        LinearLayout tools=h.dock(overlay,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,5);
        TextView color=button(tools,"Палитра  #"+id,v->palette());
        color.setBackground(h.pill(colors[id]));
        color.setTextColor(Color.red(colors[id])*3+Color.green(colors[id])*6+Color.blue(colors[id])>1460?Color.BLACK:Color.WHITE);
        String[] modes={"Строить","Красить","Стирать","Пипетка"};
        button(tools,modes[mode]+"  ↻",v->{mode=(mode+1)%4;editor();});
        button(tools,"Кисть  "+(2*radius+1),v->{radius=(radius+1)%5;editor();});
        String[] gestures={"Вращение","Сдвиг","Рисование"};
        button(tools,gestures[gesture]+"  ↻",v->{gesture=(gesture+1)%3;editor();});
        button(tools,"Вид ↺",v->{yaw=-.55f;pitch=.57f;panX=panY=0;zoom=2;});
        tip=h.badge(overlay,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,57,76);
        tip.setTextSize(11);tip.setVisibility(View.VISIBLE);
        tip.setText((file.isEmpty()?source.name:file)+(dirty?" *":"")+"  ·  Касание — кисть, два пальца — масштаб");
    }
    void palette(){
        modal("palette","Палитра  ·  #"+id);
        button(panel,"Масштаб образцов  ·  "+tile,v->{
            tile=tile==40?56:tile==56?72:40;prefs.edit().putInt("paletteSize",tile).apply();palette();
        });
        button(panel,"К рисованию",v->editor());
        int cols=Math.max(1,Math.min(360,h.getResources().getConfiguration().screenWidthDp-60)/tile);
        LinearLayout row=null;
        int count=0;
        for(int i=1;i<=255;i++){
            if(colors[i]==0)continue;
            if(count++%cols==0){row=new LinearLayout(h);panel.addView(row,-1,dp(tile));}
            int n=i;
            TextView t=text(""+n,11);t.setBackground(h.pill(colors[i]|0xff000000));
            t.setTextColor(Color.red(colors[i])*3+Color.green(colors[i])*6+Color.blue(colors[i])>1460?Color.BLACK:Color.WHITE);
            t.setOnClickListener(v->{id=n;if(mode>=2)mode=0;editor();});
            row.addView(t,dp(tile),dp(tile));
        }
    }
    void history(int op){
        int n=h.paint(op,0,0,null,null);
        if(n>0){dirty=true;editor();}else tip.setText("Нет доступных действий");
    }
    float downX,downY,startYaw,startPitch,startX,startY,lastX,lastY;
    void stroke(float x,float y){
        float size=Math.max(1,Math.min(b.getWidth(),b.getHeight()));
        int n=h.paint(mode,id,radius,new float[]{yaw,pitch,zoom,panX,panY,(2*x-b.getWidth())/size,(b.getHeight()-2*y)/size},null);
        if(n<0){tip.setText("Превышен лимит геометрии");return;}
        if(n==0){tip.setText("Нет изменений. Выберите другую грань или инструмент.");return;}
        if(mode==3){id=n;mode=1;editor();return;}
        dirty=true;tip.setText("Изменено блоков  ·  "+n+"    /    "+(file.isEmpty()?source.name:file)+" *");
    }
    boolean touch(MotionEvent e){
        if(!screen.equals("paint"))return true;
        pinch.onTouchEvent(e);
        int action=e.getActionMasked();
        float x=e.getX(),y=e.getY(),size=Math.max(1,Math.min(b.getWidth(),b.getHeight()));
        if(action==MotionEvent.ACTION_DOWN){
            moved=multi=false;startYaw=yaw;startPitch=pitch;startX=panX;startY=panY;
            downX=lastX=x;downY=lastY=y;
        }
        if(e.getPointerCount()>1)multi=true;
        if(multi)return true;
        float dx=x-downX,dy=y-downY;
        if(action==MotionEvent.ACTION_MOVE){
            if(Math.hypot(dx,dy)>b.slop)moved=true;
            if(!moved)return true;
            if(gesture==0){
                yaw=startYaw-dx*4/size;pitch=Math.max(-1.56f,Math.min(1.56f,startPitch+dy*3/size));
            }else if(gesture==1){
                float units=1.48f*1.92f*Math.max(b.frame[0],Math.max(b.frame[1],b.frame[2]))/(size*zoom);
                panX=startX-dx*units;panY=startY+dy*units;
            }else if(mode!=3 && Math.hypot(x-lastX,y-lastY)>dp(5)){
                stroke(x,y);lastX=x;lastY=y;
            }
        }else if(action==MotionEvent.ACTION_UP && !moved)stroke(x,y);
        return true;
    }
    void toast(String msg){Toast.makeText(h,msg,Toast.LENGTH_LONG).show();}
    EditText field(String hint,String value){
        EditText t=new EditText(h);t.setHint(hint);t.setText(value);t.setSingleLine(true);
        t.setTextColor(Color.WHITE);t.setHintTextColor(0xffb3bec8);
        t.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        panel.addView(t,-1,dp(48));return t;
    }
    void saveForm(){
        modal("save","Сохранить изменённую копию");
        if(!h.allowed()){
            panel.addView(text("Для записи ZIP в openTD/maps нужен доступ к файлам. Черновик останется в редакторе.",14));
            button(panel,"Запросить доступ",v->h.permission());
            button(panel,"Назад",v->editor());return;
        }
        if(!file.isEmpty())panel.addView(text("Рабочий файл  ·  "+file,13));
        if(!source.author.isEmpty())panel.addView(text("Основа  ·  "+source.name+" / "+source.author,12));
        EditText name=field("Название карты",title),by=field("Автор",author);
        button(panel,"Сохранить",v->{
            String a=name.getText().toString().trim(),who=by.getText().toString().trim();
            try{
                MapStore.validate(a,who);
                MapStore store=new MapStore(Environment.getExternalStorageDirectory());
                File target=store.target(a,title,file,false);
                if(target.exists()){
                    long date=target.lastModified(),length=target.length();
                    modal("confirm","Уже существует  ·  "+target.getName());
                    if(target.isFile() && MapStore.editable(target))
                        button(panel,"Заменить",w->write(store,target,a,who,true,date,length));
                    else panel.addView(text("Исходный файл защищён от перезаписи.",14));
                    File copy=store.target(a,title,file,true);
                    button(panel,"Сохранить отдельно  ·  "+copy.getName(),w->write(store,copy,a,who,false,0,0));
                    button(panel,"Отмена",w->saveForm());
                }else write(store,target,a,who,false,0,0);
            }catch(Exception e){toast(e.getMessage());}
        });
        button(panel,"Отмена",v->editor());
    }
    void write(MapStore store,File target,String name,String by,boolean replace,long date,long length){
        if(saving)return;
        saving=true;modal("writing","Сохранение…");
        h.worker.submit(()->{
            try{
                byte[] vox=h.exportMap();
                byte[] zip=MapStore.pack(name,by,source.name+" / "+source.author,vox,source.sceneLua);
                Home.Mod check=new Home.Mod(new ByteArrayInputStream(zip));
                if(!name.equals(check.name) || !by.equals(check.author) || !java.util.Arrays.equals(check.vox,vox))
                    throw new IOException("Ошибка проверки копии");
                store.write(target,zip,replace,date,length);
                prefs.edit().putString(key+"title",name).putString(key+"author",by)
                    .putString(key+"file",target.getName()).apply();
                h.log("editor saved vox="+vox.length+" zip="+zip.length+" replace="+replace);
                h.runOnUiThread(()->{
                    if(h.board!=b)return;
                    title=name;author=by;file=target.getName();saving=dirty=false;
                    editor();tip.setText("Сохранено  ·  openTD/maps/"+file);
                });
            }catch(Exception e){
                h.runOnUiThread(()->{
                    if(h.board!=b)return;
                    saving=false;saveForm();
                    toast("Spawn blocked".equals(e.getMessage())?"Освободите место старта игрока":e.getMessage());
                });
            }
        });
    }
    void back(){
        if(saving)return;
        if(b.state==0)pause();
        else if(screen.equals("pause"))resume();
        else if(screen.equals("paint") || screen.equals("settings") || screen.equals("exit"))pause();
        else editor();
    }
}
