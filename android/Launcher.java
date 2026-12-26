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
    static final int PAPER=Color.WHITE,INK=0xff151515;
    Launcher(Home home){
        h=home;
        prefs=h.getPreferences(0);
        width=h.getResources().getConfiguration().screenWidthDp;
        LinearLayout root=new LinearLayout(h);
        root.setBackgroundColor(PAPER);
        LinearLayout side=column(),body=column();
        root.addView(side,weight(23));
        root.addView(line(),new LinearLayout.LayoutParams(stroke(),-1));
        root.addView(body,weight(77));
        TextView logo=text("OpenTD",.053f);
        side.addView(logo,new LinearLayout.LayoutParams(-1,0,36));
        side.addView(line(),-1,stroke());
        LinearLayout nav=column();
        int pad=dp(Math.round(width*.019f));
        nav.setPadding(pad,dp(6),pad,dp(6));
        side.addView(nav,new LinearLayout.LayoutParams(-1,0,64));
        nav.setGravity(Gravity.CENTER_HORIZONTAL);
        nav.addView(new View(h),new LinearLayout.LayoutParams(-1,0,1));
        link(nav,"Настройки",v->options());
        link(nav,"О OpenTD",v->message("О OpenTD","Независимый воксельный движок для Android.\nGPL-3.0-only  ·  OpenGL ES 3\n\nИсходный код и лицензии\nhttps://github.com/rolipayr15/openTD"));
        link(nav,"Документация",v->message("Документация",
            "Настройки → Доступ к файлам. Во внутреннем накопителе появятся папки openTD.\n\nКарты — maps\nПерсонажи — characters\nОружие — guns\nСюжетные моды — storys\nДругие моды — other\n\nПоместите в раздел ZIP или папку мода и вернитесь в меню. Для сцены нужен main.xml, для скрипта — main.lua. Категория определяет вкладку. Поддержка Lua и XML частичная.\n\nНажмите на название для описания и параметров. Включённые скрипты работают во всех сценах. Импорт и журнал доступны в настройках."));
        nav.addView(new View(h),new LinearLayout.LayoutParams(-1,0,3));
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
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        status=text("",.014f);
        status.setTypeface(Typeface.DEFAULT);
        status.setTextColor(0xff565656);
        status.setMaxLines(2);
        status.setOnClickListener(v->{if(!errors.isEmpty())message("Ошибки загрузки",android.text.TextUtils.join("\n\n",errors));});
        panel.addView(status,-1,-2);
        h.status=status;
        h.setContentView(root);
        show();
    }
    int dp(int n){return h.dp(n);}
    int stroke(){return Math.max(1,dp(1));}
    LinearLayout column(){LinearLayout l=new LinearLayout(h);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout.LayoutParams weight(float w){return new LinearLayout.LayoutParams(0,-1,w);}
    View line(){View v=new View(h);v.setBackgroundColor(INK);return v;}
    GradientDrawable box(){
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(5));d.setColor(PAPER);d.setStroke(stroke(),INK);return d;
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
    void link(LinearLayout nav,String title,View.OnClickListener action){
        FrameLayout hit=new FrameLayout(h);
        TextView label=text(title,title.length()>10?.018f:.024f);
        label.setBackground(box());
        hit.addView(label,new FrameLayout.LayoutParams(-1,dp(Math.max(30,Math.min(46,width/30))),Gravity.CENTER));
        hit.setOnClickListener(action);
        nav.addView(hit,new LinearLayout.LayoutParams(-1,0,3));
    }
    void message(String title,String message){
        new AlertDialog.Builder(h).setTitle(title).setMessage(message).setPositiveButton("Закрыть",null).show();
    }
    void options(){
        String[] choices={"Доступ к файлам  ·  "+(h.allowed()?"разрешён":"запросить"),"Обновить список",
            "Импорт ZIP","Импорт из папки",h.graphicsLabel(),"Сохранить журнал","Отключить все скрипты"};
        new AlertDialog.Builder(h).setTitle("Настройки").setItems(choices,(d,i)->{
            switch(i){
            case 0:h.permission();break;
            case 1:h.refresh();break;
            case 2:h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),1);break;
            case 3:h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),3);break;
            case 4:h.enhanced=!h.enhanced;prefs.edit().putBoolean("enhanced",h.enhanced).apply();options();break;
            case 5:h.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"openTD.log"),2);break;
            case 6:prefs.edit().remove("addons").apply();show();break;
            }
        }).show();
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
            boolean on=i==h.category;
            tabs[i].setBackgroundColor(on?PAPER:0xfff2f2f2);
            tabs[i].setSelected(on);
            tabs[i].setPaintFlags(on?tabs[i].getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG:tabs[i].getPaintFlags()&~Paint.UNDERLINE_TEXT_FLAG);
        }
        ArrayList<Item> visible=new ArrayList<>();
        for(Item m:items)if(m.tab==h.category)visible.add(m);
        Set<String> active=h.enabled();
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
                TextView title=text(item.name+"  /  Автор: "+item.author,.021f);
                title.setGravity(Gravity.CENTER_VERTICAL);
                title.setOnClickListener(v->details(item));
                row.addView(title,new LinearLayout.LayoutParams(0,-1,1));
                boolean on=active.contains(item.id);
                TextView action=text(item.scene?"Играть":on?"Отключить":"Включить",item.scene?.021f:.016f);
                action.setTypeface(Typeface.DEFAULT_BOLD);action.setBackground(box());
                FrameLayout hit=new FrameLayout(h);
                hit.setOnClickListener(v->activate(item,on));
                hit.addView(action,new FrameLayout.LayoutParams(-1,dp(36),Gravity.CENTER));
                row.addView(hit,dp(Math.max(96,Math.min(185,width/8))),dp(48));
                return cell;
            }
        });
        String hint=loading?"Поиск модов…":visible.isEmpty()?"Пока пусто  ·  openTD/"+Library.DIRS[h.category]:"";
        if(!errors.isEmpty())hint+="   Показать ошибки ("+errors.size()+")";
        status.setText(hint);
    }
    void details(Item item){
        AlertDialog.Builder d=new AlertDialog.Builder(h).setTitle(item.name)
            .setMessage(item.author+"\n\n"+item.desc+"\n\n"+item.path).setNegativeButton("Закрыть",null);
        if(item.scene)d.setPositiveButton("Настроить сцену",(a,b)->h.settings(item.id));
        if(item.local!=null)d.setNeutralButton("Удалить",(a,b)->new AlertDialog.Builder(h)
            .setMessage("Удалить локальную копию?").setNegativeButton("Отмена",null)
            .setPositiveButton("Удалить",(c,k)->{if(item.local.delete())h.refresh();}).show());
        d.show();
    }
    void activate(Item item,boolean on){
        if(loading || h.launcher!=this)return;
        if(!on && item.id.startsWith("shared-") && !prefs.getBoolean("trusted/"+item.id,false)){
            new AlertDialog.Builder(h).setTitle(item.name)
                .setMessage(item.path+"\n\nЯ имею право использовать эти файлы и доверяю этому моду. Скрипты могут менять поведение игры.")
                .setNegativeButton("Отмена",null).setPositiveButton("Подтверждаю",(a,b)->{
                    prefs.edit().putBoolean("trusted/"+item.id,true).apply();
                    activate(item,false);
                }).show();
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
                m.lua=scripts.toByteArray();
                h.runOnUiThread(()->{
                    if(h.launcher==this && h.active && !h.isDestroyed())h.play(m,item.id);
                });
            }catch(Exception e){h.runOnUiThread(()->{if(h.launcher==this){loading=false;h.error(e);}});}
        });
    }
}
