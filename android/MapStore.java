// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import java.io.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class MapStore {
    final File dir;
    MapStore(File storage)throws IOException {
        File root=new File(storage.getCanonicalFile(),"openTD");
        Library.check(root);
        dir=new File(root,"maps");
        Library.check(dir);
        if(!dir.isDirectory() && !dir.mkdirs())throw new IOException("Нет доступа к openTD/maps");
    }
    static void validate(String title,String author)throws IOException {
        if(title.trim().isEmpty() || author.trim().isEmpty())throw new IOException("Заполните название и автора");
        if(title.startsWith(".") || title.endsWith(".") || title.matches(".*[\\\\/:*?\"<>|\\p{Cntrl}].*")
            || title.getBytes(UTF_8).length>210 || author.length()>100)
            throw new IOException("Проверьте длину и символы в названии и имени автора");
    }
    File target(String title,String previous,String active,boolean separate)throws IOException {
        validate(title,"ok");
        Library.check(dir);
        String name=title+".zip";
        if(!separate && title.equalsIgnoreCase(previous) && !active.isEmpty()
                && active.endsWith(".zip") && active.equals(new File(active).getName()))name=active;
        if(separate){
            int i=1;
            do{name=title+" ("+(i++)+").zip";}while(new File(dir,name).exists());
        }
        File file=new File(dir,name);
        Library.check(file);
        return file;
    }
    static byte[] pack(String title,String author,String source,byte[] vox,byte[] script)throws IOException {
        validate(title,author);
        Properties p=new Properties();
        p.setProperty("name",title);p.setProperty("author",author);
        p.setProperty("description","Копия карты «"+source+"»");
        p.setProperty("editor","openTD");
        StringWriter writer=new StringWriter();
        p.store(writer,null);
        return Catalog.pack(writer.toString().getBytes(UTF_8),vox,script);
    }
    static boolean editable(File f){
        try{
            Library.check(f);
            Catalog c=Library.open(f);
            if(c.choices().size()!=1 || !c.data.containsKey("main.xml"))return false;
            Properties p=new Properties();
            p.load(new StringReader(new String(c.load("info.txt",16384),UTF_8)));
            return "openTD".equals(p.getProperty("editor"));
        }catch(Exception e){return false;}
    }
    void write(File file,byte[] data,boolean replace,long modified,long length)throws IOException {
        Library.check(dir);
        if(!file.getParentFile().equals(dir))throw new IOException("Недопустимый путь");
        File temp=File.createTempFile(".draft-",".tmp",dir);
        boolean reserved=false;
        try{
            try(FileOutputStream s=new FileOutputStream(temp)){s.write(data);s.getFD().sync();}
            Library.check(file);
            if(replace){
                if(!file.isFile() || !editable(file) || modified!=file.lastModified() || length!=file.length())
                    throw new IOException("Файл изменился. Повторите сохранение.");
            }else{
                reserved=file.createNewFile();
                if(!reserved)throw new IOException("Имя уже занято. Повторите сохранение.");
            }
            if(!temp.renameTo(file))throw new IOException("Не удалось записать карту");
            reserved=false;
        }finally{
            temp.delete();
            if(reserved && file.length()==0)file.delete();
        }
    }
}
