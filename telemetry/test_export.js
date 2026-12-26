// SPDX-License-Identifier: GPL-3.0-only
// Run after lua test_export.lua /tmp/probe.rect
const {chromium}=require("playwright"),fs=require("fs"),assert=require("assert");
const file=process.argv[2]||"/tmp/probe.rect";
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM||"/usr/bin/chromium"});
 try{
 const page=await browser.newPage();
 await page.setContent(fs.readFileSync(__dirname+"/Export.html","utf8"));
 const rectangles=fs.readFileSync(file,"utf8").split("page\n").filter(Boolean);
 const result=await page.evaluate(async list=>{
   const source=document.createElement("canvas"),g=source.getContext("2d");
   source.width=1440;source.height=800;
   pages=new Map();
   for(const rows of list.reverse()){
     for(const row of rows.trim().split("\n")){
       const [x,y,w,h,c]=row.split(" ").map(Number);
       g.fillStyle=["black","white","magenta"][c];g.fillRect(x,y,w,h);
     }
     let part;
     for(const scale of [.52,.75,1,1.08]){
       canvas.width=1440*scale+11;canvas.height=800*scale+37;
       ctx.drawImage(source,3,29,1440*scale,800*scale);
       const {width:w,height:h}=canvas,pixels=ctx.getImageData(0,0,w,h).data;
       part=decode(pixels,w,h);
       if(!part)throw Error("Frame missing at "+scale);
       for(let y=81;y<90;y++)for(let x=81;x<90;x++) pixels[4*(Math.floor(29+y*scale)*w+Math.floor(3+x*scale))+1]=255;
       if(decode(pixels,w,h))throw Error("Corrupt frame accepted");
     }
     if(part.index!==part.count)accept(part);
     accept(part);
   }
   if(!download)throw Error("Expected download");
   return $("save").download;
 },rectangles);
 assert(result.endsWith(".txt"));
 const wait=page.waitForEvent("download");
 await page.click("#save");
 const download=await wait;
 assert.deepStrictEqual(fs.readFileSync(await download.path()),fs.readFileSync(file+".txt"));
 console.log("Browser export matches the complete Lua report",result);
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
