// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Launcher {
    static final String[] TABS={"Карты","Персонажи","Оружие","Сюжетные\nмоды","Другие моды"};
    final Home h;
    final int width;
    final TextView[] tabs=new TextView[5];
    final ListView list;
    final TextView status;
    final ArrayList<Item> items=new ArrayList<>();
    final ArrayList<String> errors=new ArrayList<>();
    final SharedPreferences prefs;
    boolean loading=true;
    final int PAPER,INK,accent,surface,contrast;
    Launcher(Home home){
        h=home;
        prefs=h.getPreferences(0);
        width=h.getResources().getConfiguration().screenWidthDp;
        int theme=prefs.getInt("theme",0);
        boolean dark=theme==0 || (theme>=2 && (h.getResources().getConfiguration().uiMode&48)==32);
        boolean monet=theme==3 && Build.VERSION.SDK_INT>=31;
        PAPER=monet?h.getColor(dark?android.R.color.system_neutral1_900:android.R.color.system_neutral1_10):dark?Color.BLACK:Color.WHITE;
        INK=dark?0xfff4f4f4:0xff151515;
        surface=monet?h.getColor(dark?android.R.color.system_neutral2_800:android.R.color.system_neutral2_100):dark?0xff191b1d:0xffeff0f2;
        accent=monet?h.getColor(dark?android.R.color.system_accent1_200:android.R.color.system_accent1_600):
            theme==3?(dark?0xffd0bcff:0xff6750a4):INK;
        contrast=dark?Color.BLACK:Color.WHITE;
        h.getWindow().setStatusBarColor(PAPER);
        h.getWindow().setNavigationBarColor(PAPER);
        h.getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|
            (Build.VERSION.SDK_INT>=26?View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:0));
        LinearLayout root=new LinearLayout(h);
        root.setBackgroundColor(PAPER);
        LinearLayout side=column();body=column();
        root.addView(side,weight(23));
        root.addView(line(),new LinearLayout.LayoutParams(stroke(),-1));
        right=new FrameLayout(h);root.addView(right,weight(77));
        right.addView(body,-1,-1);
        scroll=new ScrollView(h);right.addView(scroll,-1,-1);
        content=column();content.setPadding(dp(18),dp(6),dp(18),dp(18));scroll.addView(content);
        TextView logo=text("OpenTD",.047f);
        side.addView(logo,new LinearLayout.LayoutParams(-1,0,24));
        LinearLayout nav=column();
        nav.setPadding(dp(9),0,dp(9),dp(8));
        side.addView(nav,new LinearLayout.LayoutParams(-1,0,76));
        for(int i=0;i<sections.length;i++){
            int n=i;
            TextView link=links[i]=text(sections[i],.018f);
            link.setOnClickListener(v->{if(n==5)h.finishAndRemoveTask();else navigate(n);});
            LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,0,1);
            size.setMargins(0,dp(3),0,dp(3));nav.addView(link,size);
        }
        LinearLayout header=new LinearLayout(h);
        body.addView(header,-1,dp(Math.max(46,Math.min(64,width/20))));
        float[] sizes={15,21,21,16,27};
        for(int i=0;i<5;i++){
            int index=i;
            if(i!=0)header.addView(line(),stroke(),-1);
            TextView tab=tabs[i]=text(TABS[i],i==3?.015f:.021f);
            tab.setOnClickListener(v->{h.category=index;show();});
            header.addView(tab,weight(sizes[i]));
        }
        body.addView(line(),-1,stroke());
        LinearLayout panel=column();
        panel.setBackground(box());
        panel.setPadding(dp(10),dp(8),dp(10),dp(5));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
        lp.setMargins(dp(10),dp(10),dp(6),dp(6));
        body.addView(panel,lp);
        list=new ListView(h);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(true);
        list.setScrollbarFadingEnabled(false);
        list.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        if(Build.VERSION.SDK_INT>=29)list.setVerticalScrollbarThumbDrawable(round(accent));
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScrollStateChanged(AbsListView v,int state){}
            public void onScroll(AbsListView v,int first,int count,int total){
                if(shown>=0 && total>0 && v.getChildCount()>0 && !restoring){
                    h.positions[shown]=first;h.offsets[shown]=v.getChildAt(0).getTop();
                }
            }
        });
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        status=text("",.014f);
        status.setTypeface(Typeface.DEFAULT);
        status.setTextColor(INK);
        status.setMaxLines(2);
        status.setOnClickListener(v->{if(!errors.isEmpty())message("Ошибки загрузки",android.text.TextUtils.join("\n\n",errors));});
        panel.addView(status,-1,-2);
        h.status=status;
        h.setContentView(root);
        navigate(h.section);
    }
    boolean restoring;
    int dp(int n){return h.dp(n);}
    int stroke(){return Math.max(1,dp(1));}
    LinearLayout column(){LinearLayout l=new LinearLayout(h);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout.LayoutParams weight(float w){return new LinearLayout.LayoutParams(0,-1,w);}
    View line(){View v=new View(h);v.setBackgroundColor(INK);return v;}
    GradientDrawable box(){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(5));d.setColor(PAPER);d.setStroke(stroke(),(INK&0xffffff)|0x44000000);return d;
    }
    TextView text(String title,float ratio){
        TextView t=new TextView(h);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(INK);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT,Typeface.BOLD_ITALIC);
        t.setTextSize(Math.max(11,Math.min(1200,width)*ratio));
        t.setIncludeFontPadding(false);
        t.setPadding(dp(3),dp(1),dp(3),dp(1));
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }
    final String[] sections={"Главная","Мультиплеер","Настройки","Документация","О OpenTD","Выход"};
    final TextView[] links=new TextView[sections.length];
    FrameLayout right;
    LinearLayout body,content;
    ScrollView scroll;
    int shown=-1;
    boolean sub;
    void navigate(int page){
        h.section=page;
        sub=false;
        for(int i=0;i<links.length;i++)mark(links[i],page==i);
        if(page==0){
            scroll.setVisibility(View.GONE);
            body.setVisibility(View.VISIBLE);
            h.status=status;
            show();return;
        }
        begin(sections[page]);
        sub=false;
        switch(page){
        case 1:
            TextView soon=text("Soon...",.047f);
            soon.setTextColor(accent);
            content.addView(soon,-1,dp(150));break;
        case 2:options();break;
        case 3:
            note("Добавление модов","В настройках откройте доступ к файлам или выберите ручной импорт. Папки в openTD соответствуют вкладкам.");
            for(int i=0;i<5;i++)note(TABS[i].replace('\n',' '),"openTD/"+Library.DIRS[i]);
            note("Формат","ZIP или папка с main.xml для сцены или main.lua для скрипта. Включённый скрипт действует во всех сценах. Поддержка Lua и XML частичная.");
            note("Управление","Слева движение, справа обзор. Коснитесь мира для удара или нажмите «Удар» по прицелу. Удерживайте присед. Кнопка ••• открывает свет, время суток, камеру и сброс.");
            note("Редактор карты","Пауза → Редактор карты. Нажмите на грань для мазка. Вращение, сдвиг и рисование переключаются внизу, масштаб меняется двумя пальцами. Сохранение создаёт ZIP в openTD/maps. При совпадении названия можно заменить рабочую копию или создать следующую с номером.");
            note("Lua HUD","UiSetAccent(r,g,b)  ·  UiShowCrosshair(true)  ·  UiShowObjective(true)  ·  UiSetLabel(\"Текст\")");
            break;
        case 4:
            note("OpenTD   /   0.10.0 Beta 1","Независимый воксельный движок для Android.\nGPL-3.0-only   ·   OpenGL ES 3   ·   ARM64\n\nПроект не связан с Tuxedo Labs.");
            action("Исходный код и лицензии  ↗",v->{
                try{h.startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://github.com/rolipayr15/openTD")));}
                catch(ActivityNotFoundException e){h.error(e);}
            });break;
        }
    }
    void mark(TextView t,boolean on){
        t.setSelected(on);t.setTextColor(on?contrast:INK);
        t.setBackground(round(on?accent:surface));
    }
    GradientDrawable round(int fill){
        GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(10));return d;
    }
    void begin(String title){
        sub=true;
        body.setVisibility(View.GONE);scroll.setVisibility(View.VISIBLE);
        content.removeAllViews();scroll.scrollTo(0,0);
        TextView heading=text(title,.029f);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(heading,-1,dp(50));
        h.status=new TextView(h);h.status.setTextColor(accent);
        content.addView(h.status,-1,-2);
    }
    void note(String title,String value){
        TextView t=text(title,.018f);
        t.setTextColor(accent);t.setGravity(Gravity.START);
        content.addView(t,-1,-2);
        if(value.isEmpty())return;
        TextView msg=new TextView(h);msg.setText(value);msg.setTextSize(15);
        msg.setTextColor(INK);msg.setPadding(dp(3),dp(6),dp(3),dp(14));
        content.addView(msg,-1,-2);
    }
    TextView action(String title,View.OnClickListener click){
        TextView t=text(title,.017f);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setPadding(dp(14),0,dp(14),0);
        t.setTypeface(Typeface.DEFAULT_BOLD);t.setBackground(round(surface));t.setOnClickListener(click);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(48));lp.bottomMargin=dp(6);
        content.addView(t,lp);return t;
    }
    void message(String title,String msg){
        begin(title);note("",msg);action("Назад",v->navigate(h.section));
    }
    void choice(String key,String[] labels,int selected,java.util.function.IntConsumer apply){
        LinearLayout row=new LinearLayout(h);content.addView(row,-1,dp(56));
        TextView[] buttons=new TextView[labels.length];
        for(int i=0;i<labels.length;i++){
            int n=i;
            TextView b=buttons[i]=text(labels[i],.015f);
            b.setTypeface(Typeface.DEFAULT_BOLD);mark(b,i==selected);
            LinearLayout.LayoutParams lp=weight(1);lp.setMargins(dp(2),dp(4),dp(2),dp(4));row.addView(b,lp);
            b.setOnClickListener(v->{
                prefs.edit().putInt(key,n).apply();
                for(int j=0;j<buttons.length;j++)mark(buttons[j],j==n);
                apply.accept(n);
            });
        }
    }
    void toggle(String title,String key,boolean fallback){
        Switch sw=new Switch(h);
        sw.setText(title);sw.setTextSize(15);sw.setTextColor(INK);sw.setChecked(prefs.getBoolean(key,fallback));
        sw.setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
        sw.setTrackTintList(android.content.res.ColorStateList.valueOf((INK&0xffffff)|0x55000000));
        sw.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean(key,on).apply();
            if(key.equals("enhanced"))h.enhanced=on;
        });
        content.addView(sw,-1,dp(48));
    }
    void options(){
        note("Тема меню","");
        choice("theme",new String[]{"Чёрная","Белая","Системная","Monet • M3"},prefs.getInt("theme",0),n->h.refresh());
        note("Разрешение 3D","");
        choice("resolution",new String[]{"Авто","50%","67%","80%","100%"},prefs.getInt("resolution",0),n->{});
        note("Графика","Авто ограничивает высоту кадра до 810 пикселей. Интерфейс сохраняет разрешение экрана.");
        toggle("Отражения и свечение","enhanced",true);
        toggle("Динамические тени","shadows",true);
        toggle("Мелкие осколки","debris",true);
        note("Интерфейс","");
        toggle("FPS, время кадра, джиттер и разрешение","stats",false);
        toggle("Прицел","aim",true);
        toggle("Подсказки задания","objective",true);
        note("Моды и файлы","Разрешение на все файлы нужно для автопоиска в openTD. Можно использовать ручной импорт без этого разрешения.");
        action("Доступ к файлам   ·   "+(h.allowed()?"Разрешён":"Запросить"),v->h.permission());
        action("Обновить список",v->{h.section=0;h.refresh();});
        action("Импорт ZIP",v->h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1));
        action("Импорт из папки",v->h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),3));
        action("Отключить все скрипты",v->{prefs.edit().remove("addons").apply();navigate(0);});
        action("Сохранить журнал",v->h.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"openTD.log"),2));
    }
    interface Loader {Home.Mod load()throws Exception;}
    static class Item {
        final String name,author,desc,id,path;
        final boolean scene;
        final int tab;
        final File local;
        final Loader loader;
        Item(Home.Mod m,int category,String key,String origin,File saved,Loader read){
            name=m.name;author=m.author;desc=m.desc;id=key;path=origin;
            scene=m.vox!=null;tab=category;local=saved;loader=read;
        }
    }
    static String fingerprint(String path,Home.Mod m)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        hash.update(path.getBytes(UTF_8));
        hash.update((byte)0);
        hash.update(m.lua);
        if(m.vox!=null)hash.update(m.vox);
        return "shared-"+android.util.Base64.encodeToString(hash.digest(),android.util.Base64.NO_WRAP);
    }
    void index(){
        ArrayList<Item> result=new ArrayList<>();
        ArrayList<String> problems=new ArrayList<>();
        for(String asset:new String[]{"bridge.zip","beacon.zip"})try{
            Loader read=()->new Home.Mod(h.getAssets().open(asset));
            result.add(new Item(read.load(),0,asset,"Встроенная карта",null,read));
        }catch(Exception e){problems.add(asset+" — "+e.getMessage());}
        File[] local=h.getFilesDir().listFiles((dir,n)->n.endsWith(".zip"));
        if(local!=null)for(File f:local)try{
            Loader read=()->new Home.Mod(new FileInputStream(f));
            Home.Mod m=read.load();
            result.add(new Item(m,prefs.getInt("tab/"+f.getName(),m.vox==null?4:0),f.getName(),"Импорт",f,read));
        }catch(Exception e){problems.add(f.getName()+" — "+e.getMessage());}
        if(h.allowed())try{
            Library.scan(Environment.getExternalStorageDirectory(),new Library.Visitor(){
                public void entry(int i,File pack,Catalog c,String entry)throws Exception{
                    Home.Mod m=new Home.Mod(c,entry);
                    String path="openTD/"+Library.DIRS[i]+"/"+pack.getName()+"/"+entry;
                    String key=fingerprint(path,m);
                    result.add(new Item(m,i,key,path,null,()->{
                        Home.Mod fresh=new Home.Mod(Library.open(pack),entry);
                        if(!key.equals(fingerprint(path,fresh)))throw new IOException("Мод изменён. Обновите список.");
                        return fresh;
                    }));
                }
                public void problem(int i,String path,Exception e){
                    if(problems.size()<50)problems.add(Library.DIRS[i]+"/"+path+" — "+e.getMessage());
                }
            });
        }catch(Exception e){problems.add(e.toString());}
        h.runOnUiThread(()->{
            if(h.launcher!=this || h.isDestroyed() || h.isFinishing())return;
            items.addAll(result);errors.addAll(problems);loading=false;
            Set<String> active=h.enabled();
            for(Item item:items)active.remove(item.id);
            if(!active.isEmpty()){
                Set<String> keep=h.enabled();keep.removeAll(active);
                prefs.edit().putStringSet("addons",keep).apply();
                errors.add("Изменённые или недоступные скрипты отключены. Проверьте список модов.");
            }
            show();
        });
    }
    void show(){
        for(int i=0;i<tabs.length;i++){
            mark(tabs[i],i==h.category);
        }
        ArrayList<Item> visible=new ArrayList<>();
        for(Item m:items)if(m.tab==h.category)visible.add(m);
        Set<String> active=h.enabled();
        restoring=true;
        shown=h.category;
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return visible.size();}
            public Item getItem(int i){return visible.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Item item=getItem(i);
                FrameLayout cell=new FrameLayout(h);
                cell.setPadding(dp(2),dp(6),dp(2),dp(6));
                LinearLayout row=new LinearLayout(h);
                row.setBackground(box());row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(7),dp(4),dp(5),dp(4));

                cell.addView(row,-1,-2);
                String display=item.name;
                if(item.path.startsWith("openTD/maps/")){
                    String[] parts=item.path.split("/");
                    if(parts.length==4 && parts[2].endsWith(".zip") && !parts[2].equals(display+".zip"))
                        display+="  ·  "+parts[2];
                }
                TextView title=text(display+"  /  Автор: "+item.author,.021f);
                title.setGravity(Gravity.CENTER_VERTICAL);
                title.setOnClickListener(v->details(item));
                row.addView(title,new LinearLayout.LayoutParams(0,-1,1));
                boolean on=active.contains(item.id);
                TextView action=text(item.scene?"Играть":on?"Отключить":"Включить",item.scene?.021f:.016f);
                action.setTypeface(Typeface.DEFAULT_BOLD);mark(action,item.scene || on);
                FrameLayout hit=new FrameLayout(h);
                hit.setOnClickListener(v->activate(item,on));
                hit.addView(action,new FrameLayout.LayoutParams(-1,dp(36),Gravity.CENTER));
                row.addView(hit,dp(Math.max(96,Math.min(185,width/8))),dp(48));
                return cell;
            }
        });
        list.setSelectionFromTop(Math.min(h.positions[shown],Math.max(0,visible.size()-1)),h.offsets[shown]);
        list.post(()->restoring=false);
        String hint=loading?"Поиск модов…":visible.isEmpty()?"Пока пусто  ·  openTD/"+Library.DIRS[h.category]:"";
        if(!errors.isEmpty())hint+="   Показать ошибки ("+errors.size()+")";
        status.setText(hint);
    }
    void details(Item item){
        begin(item.name);
        note(item.author,item.desc+"\n\n"+item.path);
        if(item.scene)h.settings(item.id);
        if(item.local!=null)action("Удалить локальную копию",v->{
            begin("Удалить локальную копию?");
            note(item.name,"Исходные файлы останутся на устройстве.");
            action("Удалить",b->{if(item.local.delete())h.refresh();else h.status.setText("Ошибка удаления");});
            action("Отмена",b->details(item));
        });
        action("Назад",v->navigate(0));
    }
    void activate(Item item,boolean on){
        if(loading || h.launcher!=this)return;
        if(!on && item.id.startsWith("shared-") && !prefs.getBoolean("trusted/"+item.id,false)){
            begin(item.name);
            note(item.path,"Я имею право использовать эти файлы и доверяю этому моду. Скрипты могут менять поведение игры.");
            action("Подтверждаю",v->{
                prefs.edit().putBoolean("trusted/"+item.id,true).apply();
                navigate(0);activate(item,false);
            });
            action("Отмена",v->navigate(0));
            return;
        }
        Set<String> active=h.enabled();
        if(!item.scene){
            if(on)active.remove(item.id);else active.add(item.id);
            if(active.size()>8){status.setText("До 8 активных скриптов");return;}
            prefs.edit().putStringSet("addons",active).apply();show();return;
        }
        loading=true;status.setText("Загрузка…");
        h.worker.submit(()->{
            try{
                Home.Mod m=item.loader.load();
                ByteArrayOutputStream scripts=new ByteArrayOutputStream();
                scripts.write(m.lua);
                for(String id:active)for(Item add:items)if(!add.scene && id.equals(add.id)){
                    scripts.write(0);scripts.write(add.loader.load().lua);h.log("addon "+add.name);
                }
                m.sceneLua=m.lua;
                m.lua=scripts.toByteArray();
                m.sourcePath=item.path;
                h.runOnUiThread(()->{
                    if(h.launcher==this && h.active && !h.isDestroyed())h.play(m,item.id);
                });
            }catch(Exception e){h.runOnUiThread(()->{if(h.launcher==this){loading=false;h.error(e);}});}
        });
    }
}
