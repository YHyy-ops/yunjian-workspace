// Lucian #469. Capture a bounded, inert snapshot before navigating. The reader
// itself remains a single selectable DOM, even when a page animates.
const cap=(value,min,max)=>Math.max(min,Math.min(max,value))
function div(parent,name){
  const el=document.createElement('div')
  el.className=name
  parent?.append(el)
  return el
}
export function capture(area) {
  if(!area?.animate||matchMedia('(prefers-reduced-motion: reduce)').matches)return
  area.querySelector('.jb-riff')?.remove()
  const reader=area.querySelector('.reading-view')
  if(!reader||reader.textContent.length>7500||reader.getElementsByTagName('*').length>170||reader.querySelectorAll('img').length>3)return
  const box=area.getBoundingClientRect()
  const page=div(null,'jb-imprint-page')
  page.style.width=box.width+'px'
  page.style.background=getComputedStyle(area).background
  for(const part of area.children){
    if(!part.matches('.reading-view,.photo-page'))continue
    const r=part.getBoundingClientRect()
    if(!r.width)continue
    const copy=part.cloneNode(true)
    Object.assign(copy.style,{position:'absolute',left:(r.x-box.x)+'px',top:(r.y-box.y)+'px',width:r.width+'px',height:r.height+'px',margin:0})
    page.append(copy)
  }
  return {page,scroll:reader.scrollTop,width:box.width,paired:area.classList.contains('spread')}
}

export function turnLeaf(old,next,dir) {
 if(!old||!next)return
 const target=capture(next)
 if(!target)return
 const w=target.width
 if(!w||Math.abs(w-old.width)>1)return
 const spread=old.paired&&target.paired
 const hinge=spread?w*.46:0
 const N=spread?8:6,R=w-hinge,L=hinge
 const overlay=div(null,'jb-riff')
 overlay.inert=true;overlay.setAttribute('aria-hidden','true')
 overlay.style.perspective=Math.max(1500,w*2.65)+'px'
 overlay.style.perspectiveOrigin=hinge+'px 50%'
 const stamps=[]
 function print(where,source){
  const item=source.page.cloneNode(true)
  stamps.push([item,source.scroll])
  where.append(item);return item
 }
 if(spread||dir<0){
  const hold=print(overlay,old)
  if(spread)hold.style.clipPath=dir>0?'inset(0 54% 0 0)':'inset(0 0 0 46%)'
 }
 const shadow=div(overlay,'jb-riff-cast')
 shadow.style.background='linear-gradient(90deg,transparent '+Math.max(0,hinge/w*100-30)+'%,#1d2c45a6 '+hinge/w*100+'%,transparent '+(spread?85:100)+'%)'
 const top=dir>0?old:target,under=dir>0?target:old
 const strips=[]
 for(let i=0;i<N;i++){
  const strip=div(overlay,'jb-riff-slice')
  strip.style.width=(R/N+1.05)+'px'
  strip.style.left=hinge+'px'
  const front=print(strip,top)
  front.style.left=-(hinge+R*i/N)+'px'
  const back=spread?print(strip,under):null
  if(back){
   back.style.left=R*(1-i/N)+'px'
   back.style.transform='scaleX('+(-R/L)+')'
  }
  const veil=div(strip,'jb-riff-light')
  strips.push({strip,back,veil,poses:[],show:[],dim:[]})
 }
 const steps=30
 for(let k=0;k<=steps;k++){
  const f=k/steps,t=dir>0?f:1-f
  const q=t*(spread?1:.57)
  const d=-(spread?5.5*dir:5)*Math.sin(Math.PI*q)
  let angle=cap(-180*q-d*(N-1)*.5,-180,0)
  const size=(spread?R+(L-R)*(.5-.5*Math.cos(Math.PI*q)):R)/N
  let x=0,z=0
  for(const s of strips){
   const a=angle*Math.PI/180
   const c=Math.cos(a)
   s.poses.push({transform:'translate3d('+x.toFixed(2)+'px,0,'+z.toFixed(2)+'px) rotateY('+angle.toFixed(2)+'deg) scaleX('+(size*N/R).toFixed(4)+')'})
   s.show.push(c<0?1:0)
   s.dim.push((1-Math.abs(c))*.217)
   x+=c*size;z-=Math.sin(a)*size
   angle+=d
  }
 }
 next.append(overlay)
 for(const [page,scroll] of stamps)if(scroll)page.querySelector('.reading-view').scrollTop=scroll
 const timing={duration:spread?520:390,easing:'cubic-bezier(.42,.04,.25,1)',fill:'both'}
 for(const s of strips){
  s.strip.animate(s.poses,timing)
  if(spread)s.back.animate({opacity:s.show},timing)
  s.veil.animate({opacity:s.dim},timing)
 }
 const effect=shadow.animate({opacity:[0,.28,0]},timing)
 effect.finished.then(()=>overlay.remove(),()=>overlay.remove())
}
