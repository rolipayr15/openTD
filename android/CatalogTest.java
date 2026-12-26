// SPDX-License-Identifier: GPL-3.0-only
package org.opentd.beta;
import java.io.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class CatalogTest {
    static class ListVisitor implements Library.Visitor {
        String ok="",bad="";
        public void entry(int i,File f,Catalog c,String p){ok+=i;}
        public void problem(int i,String p,Exception e){bad+=i;}
    }
    static Catalog.Source file(String text){return ()->new ByteArrayInputStream(text.getBytes(UTF_8));}
    public static void main(String[] args)throws Exception{
        java.nio.file.Path disk=java.nio.file.Files.createTempDirectory("opentd");
        ListVisitor v=new ListVisitor();
        Library.scan(disk.toFile(),v);
        for(String dir:Library.DIRS)assert disk.resolve("openTD/"+dir).toFile().isDirectory();
        java.nio.file.Path folder=java.nio.file.Files.createDirectories(disk.resolve("openTD/characters/example"));
        java.nio.file.Files.write(folder.resolve("main.lua"),new byte[0]);
        java.nio.file.Files.write(disk.resolve("openTD/guns/test.ZIP"),Catalog.pack(new byte[0],null,new byte[0]));
        java.nio.file.Files.write(disk.resolve("openTD/maps/bad.zip"),new byte[0]);
        java.nio.file.Files.createSymbolicLink(disk.resolve("openTD/other/link"),folder);
        Library.scan(disk.toFile(),v);
        assert v.ok.equals("12") && v.bad.equals("04");
        MapStore store=new MapStore(disk.toFile());
        String title="Мост";
        byte[] zip=MapStore.pack(title,"Иван","Виадук",new byte[20],"x=1".getBytes(UTF_8));
        File original=store.target(title,"","",false);
        store.write(original,zip,false,0,0);
        assert MapStore.editable(original);
        File branch=store.target(title,title,original.getName(),true);
        assert branch.getName().equals("Мост (1).zip");
        store.write(branch,zip,false,0,0);
        assert store.target(title,title,branch.getName(),false).equals(branch);
        assert store.target(title,title,branch.getName(),true).getName().equals("Мост (2).zip");
        byte[] newer=MapStore.pack(title,"Юлия","Виадук",new byte[20],new byte[0]);
        try{store.write(branch,newer,false,0,0);throw new AssertionError();}catch(IOException ok){}
        store.write(branch,newer,true,branch.lastModified(),branch.length());
        assert java.util.Arrays.equals(zip,java.nio.file.Files.readAllBytes(original.toPath()));
        assert java.util.Arrays.equals(newer,java.nio.file.Files.readAllBytes(branch.toPath()));
        assert new String(Library.open(branch).load("info.txt",16384),UTF_8).contains("Юлия");
        try{store.target("../bad","","",false);throw new AssertionError();}catch(IOException ok){}
        Catalog c=new Catalog();
        c.add("Game.exe",()->{throw new AssertionError();});
        c.add("mods/A/MAIN.XML",file(""));
        c.add("mods/A/main.lua",file(""));
        c.add("mods/B/main.lua",file("#include \"MOD/lib/a.lua\"\ntick()"));
        c.add("mods/B/lib/A.lua",file("#include \"./b.lua\""));
        c.add("mods/B/lib/b.lua",file("function tick() end"));
        assert c.programs==1 && c.choices().size()==2;
        byte[] lua=c.script("mods/B/","mods/b/main.lua");
        assert new String(lua,UTF_8).equals("function tick() end\ntick()\n");
        for(String bad:new String[]{"../a","x/../../a","/abs","C:/tmp","a\\b","x//y"})
            try{Catalog.valid(bad);throw new AssertionError();}catch(IOException ok){}
        c.add("loop.lua",file("#include \"loop.lua\""));
        try{c.script("","loop.lua");throw new AssertionError();}catch(IOException ok){}
        try{c.add("mods/a/Main.XML",file(""));throw new AssertionError();}catch(IOException ok){}
        for(byte[] model:new byte[][]{null,new byte[20]}){
            Catalog z=Catalog.zip(new ByteArrayInputStream(Catalog.pack(new byte[0],model,lua)));
            assert z.choices().size()==1;
            assert z.choices().get(0).equals(model==null?"main.lua":"main.xml");
        }
    }
}
