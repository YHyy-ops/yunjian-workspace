import {canMove} from './motion'
import './bookMotion.css'

function div(parent,name){
  const el=document.createElement('div')
  el.className=name
  parent.append(el)
  return el
}

// Animate the actual directory. Only the two sides of the cover and the
// thickness of the leaves need a temporary layer. All tracks share one clock,
// so Back can turn the lid around at its current angle, even before it lands.
export function turnBook(app,id,opening,finish){
 if(!canMove())return
 const shelf=app.querySelector('.jb-library')
 const dir=app.querySelector('.book-directory')
 const source=shelf?.querySelector('[data-book="'+CSS.escape(id)+'"]')
 const landing=dir?.querySelector('.folio')
 const face=source?.querySelector('.jb-cover')
 if(!face || !landing?.offsetWidth || !source.offsetWidth)return
 const page=dir.querySelector('.contents')
 const topBar=dir.querySelector('.chapter-bar')
 const labels=dir.querySelector('.directory-meta')
 const box=app.getBoundingClientRect(),wide=box.width,high=box.height
 const pos=el=>{
   const b=el.getBoundingClientRect()
   return {x:b.x-box.x,y:b.y-box.y,w:b.width,h:b.height}
 }
 const c=pos(face),art=pos(landing),sheet=pos(page)
 if(!c.w||!art.w||!sheet.w||!sheet.h||c.y+c.h<0||c.y>high)return
 const short=sheet.y>art.y+art.h*.7
 const spine=short?wide*.5:wide*.478
 const width=Math.min(wide*(short?.444:.411),high*(short?.424:.49))
 const height=width*1.341,center=high*(short?.52:.516)
 const d=width*5.45
 const overlay=div(app,'fo-motion')
 overlay.inert=true;overlay.setAttribute('aria-hidden','true')
 overlay.style.setProperty('--ac',face.style.getPropertyValue('--ac'))
 const makePart=(parent,name,w=width,h=height)=>{
  const n=div(parent,'fo-'+name)
  n.style.width=w+'px';n.style.height=h+'px'
  return n
 }
 const desk=makePart(overlay,'deskshadow')
 const press=makePart(overlay,'press')
 const seam=div(press,'fo-seam')
 const leaf=div(press,'fo-shadowleaf')
 const cast=div(press,'fo-cast')
 const lid=makePart(overlay,'lid')
 const front=div(lid,'fo-front')
 front.append(face.cloneNode(true))
 const shine=div(front,'fo-shine')
 const edge=div(lid,'fo-depth')
 const lining=div(lid,'fo-lining')
 const board=div(lining,'fo-board')
 div(div(board,'fo-paper'),'fo-grain')
 const mount=makePart(overlay,'mount',art.w,art.h)
 mount.append(landing.querySelector('.jb-cover').cloneNode(true))
 const tracks=new Map()
 const frame=(n,transform,opacity)=>{
  if(!tracks.has(n))tracks.set(n,[])
  const data={}
  if(transform)data.transform=transform
  if(opacity!==undefined)data.opacity=opacity
  tracks.get(n).push(data)
 }
 const mix=(a,b,t)=>a+(b-a)*t
 const tr=(x,y)=>'translate3d('+x.toFixed(3)+'px,'+y.toFixed(3)+'px,0)'
 const sc=(x,y=x)=>' scale('+x.toFixed(5)+','+y.toFixed(5)+')'
 const yp=a=>' perspective('+d.toFixed(2)+'px) rotateY('+a.toFixed(3)+'deg)'
 const smooth=q=>q*q*(3-2*q)
 const duration=opening?560:437
 const figw=width*.75,figh=figw*art.h/art.w
 // The source face is cloned at its actual rendered size on older WebViews
 // (no cqw/cqh). Refresh the two size variables after insertion.
 if(!CSS.supports('width','1cqw')){
   for(const el of overlay.querySelectorAll('.jb-cover,.yart')){
     el.style.setProperty('--cw',el.clientWidth/100+'px')
     el.style.setProperty('--ch',el.clientHeight/100+'px')
   }
 }
 const inner=[...page.children]
 for(let i=0;i<=48;i++){
  const t=i/48
  const ease=(a,b)=>smooth(Math.max(0,Math.min((t-a)/(b-a),1)))
  const lift=ease(0,.505),swing=ease(.115,.805)
  const land=ease(short?.72:.59,1),expand=short?land:ease(.47,1),drift=short?ease(.596,.865):ease(.625,.955)
  const a=-180*swing
  const yCenter=mix(c.y+c.h*.5,center,lift)-Math.sin(Math.PI*lift)*Math.min(32,wide*.04)
  const xH=mix(c.x,spine,lift)
  const bw=mix(c.w,width,lift),bh=mix(c.h,height,lift)
  const outerX=short?spine:sheet.x
  const outerY=short?center:sheet.y+sheet.h/2
  const x=mix(xH,outerX,land),cy=mix(yCenter,outerY,land)
  const w=mix(bw,short?width:sheet.x-wide*.036,land),h=mix(bh,short?height:sheet.h,land)
  const sx=w/width,sy=h/height
  const coverForm=tr(x,cy-height/2)+sc(sx,sy)
  const faceOut=ease(.923,.963)
  frame(lid,coverForm+yp(a))
  frame(edge,null,1-ease(.62,.78))
  frame(shine,null,.53*Math.sin(swing*Math.PI))
  frame(board,null,1-ease(short?.637:.708,short?.788:.927))
  const insideX=mix((width-figw)*.5, (art.x-x+w)/sx,drift)
  const insideY=mix((height-figh)*.5, (art.y-cy+h*.5)/sy,drift)-(short?12*Math.sin(Math.PI*drift):0)
  const mw=mix(figw/art.w,1/sx,drift),mh=mix(figh/art.h,1/sy,drift)
  const printForm=tr(x,cy)+sc(sx,sy)+yp(a)+' translate3d('+width+'px,'+(-height/2)+'px,0) rotateY(180deg) translateZ(1.6px) '
  frame(mount,printForm+tr(insideX,insideY)+sc(mw,mh),ease(.46,.49)*(1-ease(.963,.999)))
  frame(landing,null,faceOut)
  const px=mix(xH,sheet.x,land)
  const py=mix(yCenter,sheet.y+sheet.h/2,land)
  const pw=mix(bw,sheet.w,expand),ph=mix(bh,sheet.h,land)
  const wx=pw/sheet.w,wy=ph/sheet.h
  const unfold=tr(px,py-height/2)+sc(pw/width,ph/height)
  frame(desk,unfold,.72*(1-ease(.49,.97)))
  frame(press,unfold,ease(0,.14)*(1-ease(.665,.96)))
  frame(seam,null,.88*(1-ease(.65,.97)))
  frame(leaf,yp(-16*Math.sin(Math.PI*ease(.135,.45))),1-ease(.26,.47))
  frame(cast,sc(.11+.95*Math.pow(1-swing,2),1),.85*(1-ease(.38,.81)))
  frame(page,tr(px-sheet.x,py-ph*.5-sheet.y)+sc(wx,wy))
  for(const item of inner)frame(item,sc(1,Math.min(1.3,wx/wy)),ease(item===inner[0]?.278:.325,item===inner[0]?.56:.605))
  frame(labels,tr(0,10*(1-land)),ease(.76,.998))
  frame(topBar,tr(0,-5*(1-ease(.3,.8))),ease(.3,.77))
  const fade=ease(.025,.365)
  frame(shelf,tr(0,8*fade)+sc(1-.026*fade),1-fade)
 }
 const events=[]
 const opt={duration,fill:'both',easing:'linear',direction:opening?'normal':'reverse'}
 shelf.classList.add('turning')
 dir.classList.add('fo-directory')
 source.classList.add('lifted')
 let settled=false
 function stop(){
   if(settled)return
   settled=true
   window.removeEventListener('resize',stop)
   document.removeEventListener('visibilitychange',stop)
   for(const a of events)a.cancel()
   overlay.remove()
   shelf.classList.remove('turning')
   source.classList.remove('lifted')
   dir.classList.remove('fo-directory')
   finish()
 }
 try{
   for(const [element,frames] of tracks)events.push(element.animate(frames,opt))
 }catch{
   stop()
   return
 }
 events[0].onfinish=events[0].oncancel=stop
 window.addEventListener('resize',stop)
 document.addEventListener('visibilitychange',stop)
 return {stop,reverse(){
   if(settled)return
   for(const anim of events)anim.reverse()
 }}
}
