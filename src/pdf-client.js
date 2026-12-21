import * as pdfjs from 'pdfjs-dist/legacy/build/pdf.mjs'
import workerUrl from 'pdfjs-dist/legacy/build/pdf.worker.min.mjs?url'

pdfjs.GlobalWorkerOptions.workerSrc=workerUrl
const resource = name => new URL('/pdf/'+name+'/',location.origin).href

export function documentTask(url){
  return pdfjs.getDocument({url:new URL(url,location.origin).href,
    cMapUrl:resource('cmaps'),cMapPacked:true,standardFontDataUrl:resource('standard_fonts'),
    wasmUrl:resource('wasm'),isEvalSupported:false,enableXfa:false,disableRange:true,
    useWorkerFetch:false,maxImageSize:24*1024*1024})
}
async function targetPage(pdf,dest){
  try{
    const d=typeof dest==='string'?await pdf.getDestination(dest):dest
    if(!d?.length)return
    return (Number.isInteger(d[0])?d[0]:await pdf.getPageIndex(d[0]))+1
  }catch{return undefined}
}
export async function contents(pdf){
  const rows=[]
  async function walk(items,level){
    if(level>10)return
    for(const item of items||[]){
      if(rows.length>=500)break
      const page=await targetPage(pdf,item.dest)
      if(page)rows.push({level,title:item.title,page})
      await walk(item.items,level+1)
    }
  }
  await walk(await pdf.getOutline(),1)
  return rows
}
export async function renderPage(pdf,number,width,signal){
  const page=await pdf.getPage(number)
  if(signal.aborted)throw new DOMException('cancel','AbortError')
  const base=page.getViewport({scale:1})
  const scale=Math.min(width/base.width,4000/base.height,Math.sqrt(7200000/(base.width*base.height)))
  const viewport=page.getViewport({scale})
  const canvas=document.createElement('canvas')
  canvas.width=Math.ceil(viewport.width);canvas.height=Math.ceil(viewport.height)
  const task=page.render({canvas,canvasContext:canvas.getContext('2d',{alpha:false}),viewport})
  const cancel=()=>task.cancel()
  signal.addEventListener('abort',cancel,{once:true})
  try{
    await task.promise
    const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/jpeg',.94))
    if(!blob)throw Error('无法生成此页预览')
    return blob
  }finally{
    signal.removeEventListener('abort',cancel)
    canvas.width=canvas.height=0
  }
}
export async function pageDetails(pdf,number){
  const page=await pdf.getPage(number)
  const text=(await page.getTextContent()).items.map(i=>(i.str||'')+(i.hasEOL?'\n':'')).join('')
  const links=[]
  const view=page.getViewport({scale:1})
  for(const item of await page.getAnnotations({intent:'display'})){
    if(!item.dest||!item.rect)continue
    const target=await targetPage(pdf,item.dest)
    if(!target)continue
    const [x,y,x2,y2]=view.convertToViewportRectangle(item.rect)
    links.push({x:Math.min(x,x2)/view.width,y:Math.min(y,y2)/view.height,
      w:Math.abs(x2-x)/view.width,h:Math.abs(y2-y)/view.height,page:target})
  }
  return {text,links}
}
