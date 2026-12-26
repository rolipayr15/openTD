// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import java.io.*;
import java.util.*;

final class Library {
    static final String[] DIRS={"maps","characters","guns","storys","other"};
    interface Visitor {
        void entry(int category,File pack,Catalog files,String path)throws Exception;
        void problem(int category,String path,Exception error);
    }
    static void check(File f)throws IOException {
        if(!f.getAbsoluteFile().equals(f.getCanonicalFile()))
            throw new IOException("Ссылки на другие каталоги запрещены");
    }
    static File[] children(File dir)throws IOException {
        check(dir);
        File[] list=dir.listFiles();
        if(list==null)throw new IOException("Нет доступа к "+dir.getName());
        Arrays.sort(list,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
        return list;
    }
    static void collect(File dir,String prefix,Catalog catalog,int depth,int[] budget)throws IOException {
        if(depth>12 || --budget[0]<0)throw new IOException("Слишком много каталогов");
        for(File f:children(dir)){
            check(f);
            String name=prefix+f.getName();
            if(f.isDirectory())collect(f,name+"/",catalog,depth+1,budget);
            else if(f.isFile())catalog.add(name,()->{check(f);return new FileInputStream(f);});
        }
    }
    static Catalog open(File pack)throws IOException {
        check(pack);
        if(pack.isDirectory()){
            Catalog c=new Catalog();
            collect(pack,"",c,0,new int[]{512});
            return c;
        }
        if(!pack.isFile())throw new IOException("Мод недоступен");
        return Catalog.zip(new FileInputStream(pack));
    }
    static void scan(File storage,Visitor visitor)throws IOException {
        File root=new File(storage.getCanonicalFile(),"openTD");
        check(root);
        if(!root.isDirectory() && !root.mkdir())throw new IOException("Не удалось создать openTD");
        for(int i=0;i<DIRS.length;i++){
            File dir=new File(root,DIRS[i]);
            try {
                check(dir);
                if(!dir.isDirectory() && !dir.mkdir())throw new IOException("Не удалось создать папку");
                for(File pack:children(dir)){
                    if(Thread.currentThread().isInterrupted())return;
                    if(pack.isHidden())continue;
                    try{
                        check(pack);
                        if(!pack.isDirectory() && !pack.getName().toLowerCase(Locale.ROOT).endsWith(".zip"))continue;
                        Catalog c=open(pack);
                        for(String entry:c.choices()){
                            if(Thread.currentThread().isInterrupted())return;
                            try{visitor.entry(i,pack,c,entry);}
                            catch(Exception e){visitor.problem(i,pack.getName()+"/"+entry,e);}
                        }
                    }catch(Exception e){visitor.problem(i,pack.getName(),e);}
                }
            }catch(Exception e){visitor.problem(i,DIRS[i],e);}
        }
    }
}
