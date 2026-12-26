// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// Non-executable scene data only. Directory readers are lazy: selecting one
// scenario never copies its siblings or opens a native program.
final class Catalog {
    interface Source {InputStream open() throws IOException;}
    final Map<String,Source> data=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    int programs=0,entries=0;
    static String valid(String name)throws IOException {
        if(name.isEmpty() || name.length()>320 || name.contains("\\") || name.contains(":")
                || name.indexOf('\0')>=0) throw new IOException("Недопустимый путь");
        for(String part:name.split("/",-1))
            if(part.isEmpty() || part.equals(".") || part.equals(".."))throw new IOException("Недопустимый путь");
        return name;
    }
    void add(String path,Source src)throws IOException {
        if(++entries>4096)throw new IOException("Более 4096 файлов. Выбери папку конкретного мода.");
        String p=valid(path).toLowerCase(Locale.ROOT);
        if(p.startsWith("__macosx/"))return;
        if(p.endsWith(".exe") || p.endsWith(".dll") || p.endsWith(".so"))programs++;
        if(!(p.endsWith(".xml") || p.endsWith(".vox") || p.endsWith(".lua")
                || p.endsWith("/info.txt") || p.equals("info.txt")))return;
        if(data.put(path,src)!=null)throw new IOException("Дублирующиеся имена файлов");
    }
    static byte[] read(InputStream in,int max)throws IOException {
        if(in==null)throw new IOException("Файл недоступен");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];
        for(int n;(n=in.read(buf))!=-1;) {
            if(n>max-out.size()) throw new IOException("Превышен размер данных");
            out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    static Catalog zip(InputStream stream)throws IOException {
        Catalog c=new Catalog();
        int budget=16<<20,count=0;
        try(ZipInputStream in=new ZipInputStream(stream)) {
            for(ZipEntry e;(e=in.getNextEntry())!=null;){
                if(++count>4096)throw new IOException("Слишком много записей ZIP");
                byte[] bytes=read(in,budget);
                budget-=bytes.length;
                if(!e.isDirectory())c.add(e.getName(),()->new ByteArrayInputStream(bytes));
            }
        }
        return c;
    }
    List<String> choices()throws IOException {
        List<String> main=new ArrayList<>(),other=new ArrayList<>(),models=new ArrayList<>();
        for(String name:data.keySet()){
            String p=name.toLowerCase(Locale.ROOT);
            if(p.equals("main.xml") || p.endsWith("/main.xml"))main.add(name);
            else if((p.equals("main.lua") || p.endsWith("/main.lua")) &&
                    !data.containsKey(name.substring(0,name.length()-8)+"main.xml"))main.add(name);
            else if(p.endsWith(".xml"))other.add(name);
            else if(p.endsWith(".vox"))models.add(name);
        }
        if(!main.isEmpty())return main;
        other.addAll(models);
        if(other.isEmpty())throw new IOException("Нет сценария, main.lua или VOX. Исполняемые файлы не поддерживаются.");
        return other;
    }
    byte[] load(String path,int max)throws IOException {
        Source src=data.get(valid(path));
        if(src==null)throw new IOException("Нет файла "+path);
        try(InputStream in=src.open()){return read(in,max);}
    }
    byte[] script(String root,String path)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        expand(root,path,out,new TreeSet<>(String.CASE_INSENSITIVE_ORDER),new int[]{32});
        return out.toByteArray();
    }
    void expand(String root,String path,ByteArrayOutputStream out,Set<String> stack,int[] left)throws IOException {
        if(--left[0]<0 || stack.size()>=8 || !stack.add(path))throw new IOException("Цикл или лимит #include");
        byte[] raw=load(path,65536);
        for(byte b:raw)if(b==0 || b==27)throw new IOException("Требуется текстовый Lua");
        String code=new String(raw,UTF_8);
        if(code.startsWith("\ufeff"))code=code.substring(1);
        for(String line:code.split("\n")){
            String t=line.trim();
            if(t.startsWith("#version"))throw new IOException("Директива #version пока не поддерживается");
            if(t.startsWith("#include")){
                String ref=t.substring(8).trim();
                if(!ref.startsWith("\"") || !ref.endsWith("\"") || ref.length()<3)
                    throw new IOException("Ожидается #include \"file.lua\"");
                ref=ref.substring(1,ref.length()-1);
                if(!ref.toLowerCase(Locale.ROOT).endsWith(".lua"))throw new IOException("Только локальные Lua");
                String dir=path.substring(0,path.lastIndexOf('/')+1);
                if(ref.regionMatches(true,0,"MOD/",0,4)){ref=ref.substring(4);dir=root;}
                else if(ref.startsWith("./"))ref=ref.substring(2);
                expand(root,dir+valid(ref),out,stack,left);
            } else {
                out.write(line.getBytes(UTF_8));
                out.write('\n');
                if(out.size()>65536)throw new IOException("Lua больше 64 КиБ");
            }
        }
        stack.remove(path);
    }
    static void put(ZipOutputStream zip,String path,byte[] content)throws IOException {
        zip.putNextEntry(new ZipEntry(path));zip.write(content);zip.closeEntry();
    }
    static byte[] pack(byte[] info,byte[] vox,byte[] lua)throws IOException {
        if(info.length+(vox==null?0:vox.length)+lua.length+256>4<<20) throw new IOException("Сцена больше 4 МиБ");
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(output)) {
            put(zip,"info.txt",info);
            if(vox==null){
                put(zip,"main.lua",lua);
            } else {
            put(zip,"model.vox",vox);
            String xml="<scene><vox file=\"MOD/model.vox\"/>";
            if(lua.length>0){
                put(zip,"main.lua",lua);
                xml+="<script file=\"MOD/main.lua\"/>";
            }
            put(zip,"main.xml",(xml+"</scene>").getBytes(UTF_8));
            }
        }
        return output.toByteArray();
    }
}
