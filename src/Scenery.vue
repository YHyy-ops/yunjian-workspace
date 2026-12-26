<script setup>
import {canMove,motion} from './motion'
import {onMounted, onBeforeUnmount, ref, watch} from 'vue'

const props = defineProps({scene: String, progress: Number, quiet: Boolean})
const weather = ref()
const phase = matchMedia('(prefers-reduced-motion: reduce)')
let resize, pending, currentLayer, oldLayer, release
function node(parent, type, name) {
 const el = document.createElement(type)
 if (name) el.className = name
 parent?.append(el)
 return el
}
const div = (at, name) => node(at, 'div', name)

function drift() {
 if (!currentLayer) return
 for (const layer of currentLayer.querySelectorAll('[data-drift]')) {
  layer.style.transform = 'translate3d('+(-props.progress * Number(layer.dataset.drift)).toFixed(3)+'%,0,0)'
 }
}
function paint() {
 const root = weather.value
 const w = root.clientWidth, h = root.clientHeight
 if (!w || !h) return
 // Limit full-screen buffers on high DPI Android tablets. Keep only the outgoing
 // layer for the duration of a crossfade, never all three full scenes.
 const dpr = Math.min(devicePixelRatio || 1, 1.55, Math.sqrt(2100000/(w*h)))
 const key = [props.scene,w,h,dpr].join(':')
 if (currentLayer?.dataset.size === key) return
 oldLayer?.remove()
 oldLayer = currentLayer
 lightCanvas = null
 const host = currentLayer = div(root, 'jb-land jb-'+props.scene)
 host.dataset.size = key
 const sheet = (name, drift = 0) => {
  const canvas = node(host, 'canvas', name)
  if (drift) canvas.dataset.drift = drift
  const width = w * (drift ? 1.16 : 1)
  canvas.width = Math.round(width*dpr)
  canvas.height = Math.round(h*dpr)
  const ctx = canvas.getContext('2d')
  ctx.scale(dpr,dpr)
  return {ctx,canvas,w:width,h,dpr}
 }
 if (props.scene==='sun') drawSun(sheet('jb-windows'),sheet('jb-leaves',3.1))
 else if (props.scene==='sky') drawCoast(sheet('jb-weather-base'),sheet('jb-cloud-banks',3.6),sheet('jb-shoal',10.2))
 else aurora(host)
 drift()
 clearTimeout(release)
 if (oldLayer && canMove() && oldLayer.className !== host.className) {
  host.animate([{opacity:0},{opacity:1}], {duration:510,easing:'ease-out'})
  release = setTimeout(()=>{oldLayer?.remove(); oldLayer=null},530)
 } else {oldLayer?.remove();oldLayer=null}
 refreshLight()
}
function requestDraw() {
 cancelAnimationFrame(pending)
 pending = requestAnimationFrame(paint)
}
function follow(e) {
 if (props.scene !== 'aura' || props.quiet || !canMove()) return
 aimPoint = {x:e.clientX/innerWidth, y:e.clientY/innerHeight}
}
function resetAim(e) {
 if (e.type !== 'pointerup' || e.pointerType !== 'mouse') aimPoint = null
}
onMounted(()=>{
 texture(weather.value)
 resize = new ResizeObserver(requestDraw)
 resize.observe(weather.value)
 document.addEventListener('visibilitychange',refreshLight)
 phase.addEventListener('change',refreshLight)
 document.addEventListener('pointermove',follow)
 document.addEventListener('pointerup',resetAim)
 document.addEventListener('pointerleave',resetAim)
 requestDraw()
})
watch(()=>props.scene, requestDraw)
watch(()=>props.progress, drift)
watch([()=>props.quiet,motion], refreshLight)
onBeforeUnmount(()=>{
 resize?.disconnect()
 cancelAnimationFrame(pending)
 cancelAnimationFrame(animLight)
 clearTimeout(release)
 document.removeEventListener('visibilitychange',refreshLight)
 phase.removeEventListener('change',refreshLight)
 document.removeEventListener('pointermove',follow)
 document.removeEventListener('pointerup',resetAim)
 document.removeEventListener('pointerleave',resetAim)
})
const seedRandom=start=>()=>((start=Math.imul(1664525,start)+1013904223>>>0)/4294967296)
function texture(at){
 const layer=div(at,'jb-rough')
 const n=node(null,'canvas')
 n.width=n.height=108
 const c=n.getContext('2d')
 const mix=c.createImageData(108,108),prng=seedRandom(31)
 for(let i=0;i<mix.data.length;i+=4){
  const v=prng()*255
  mix.data[i]=mix.data[i+1]=mix.data[i+2]=v
  mix.data[i+3]=255
 }
 c.putImageData(mix,0,0)
 layer.style.backgroundImage='url('+n.toDataURL()+')'
}
function grad(cx,p,stops){
 const g=p.length===6?cx.createRadialGradient(...p):cx.createLinearGradient(...p)
 for(const [t,col] of stops)g.addColorStop(t,col)
 return g
}
function drawSun(base,leaves){
 const {ctx:c,w,h,dpr}=base
 const m=Math.min(w,h),ratio=w/h
 const rand=seedRandom(124)
 const wash=grad(c,[.06*w,-20,.84*w,h],[[0,'#dadee7'],[.24,'#e1e6e9'],[.68,'#c9d5e3'],[1,'#ebebed']])
 c.fillStyle=wash;c.fillRect(0,0,w,h)
 c.save()
 const l=ratio<1?.78:1
 c.transform(1,-.30*l,-.50*l,1,w*.135,h*.048)
 c.filter='blur('+(m*dpr*.013).toFixed(1)+'px)'
 const pitch=Math.max(.365*w,162)
 let start=-pitch
 for(let col=0;col<6;col++){
  const x=start+col*pitch
  let y=-.88*h
  for(let row=0;row<=4;row++){
   const ww=pitch-Math.min(28,.037*w)
   const hh=h*.623
   c.fillStyle=grad(c,[x,y,x+.65*ww,y+hh],[[0,'#fffbf2de'],[.45,'#fffef6e6'],[1,'#fffef8ae']])
   c.fillRect(x,y,ww,hh)
   y+=hh+h*.046
  }
 }
 c.restore()
 c.fillStyle=grad(c,[w*.12,h*.96,0,w*.12,h*.96,w*.86],[[0,'#fffaf0b0'],[1,'#fffaf000']])
 c.fillRect(0,0,w,h)
 const f=leaves.ctx,W=leaves.w,H=leaves.h
 const S=Math.max(.64,Math.min(1.06,w/940))
 function plant(x,y,unit,angle,fog,alpha){
  const sheet=node(null,'canvas')
  const z=Math.min(1.45,leaves.dpr)
  sheet.width=Math.ceil(W*z);sheet.height=Math.ceil(H*z)
  const p=sheet.getContext('2d')
  p.setTransform(z,0,0,z,0,0)
  p.translate(x,y);p.rotate(angle);p.scale(unit,unit)
  p.lineCap='round';p.lineJoin='round'
  function leaf(lx,ly,dir,len,thick){
   p.save()
   p.translate(lx,ly);p.rotate(dir)
   p.beginPath()
   p.moveTo(-1,0)
   const cur=(rand()-.5)*len*.29
   p.bezierCurveTo(len*.38,cur-thick,len*.57,cur-thick*.84,len,cur)
   p.bezierCurveTo(len*.81,cur+thick*.49,len*.47,cur+thick*1.18,0,0)
   p.fillStyle='rgba(37,58,70,'+(.51+rand()*.47)+')'
   p.fill();p.restore()
  }
  function branch(x,y,a,d,depth){
   const bend=(rand()-.5)*.8
   let xp=x,yp=y
   const count=depth>1?5:6
   for(let i=0;i<count;i++){
    const ag=a+i/count*bend,u=d/count
    const xx=xp+Math.cos(ag)*u,yy=yp+Math.sin(ag)*u
    p.strokeStyle='#263b47cb'
    p.lineWidth=(depth+1)*(1.13-.49*i/count)
    p.beginPath();p.moveTo(xp,yp);p.lineTo(xx,yy);p.stroke()
    const side=(i%2===0)?1:-1
    if(depth&&i>=1&&(depth===2||i%2)){
     branch(xx,yy,ag+side*(.38+rand()*.77),d*(.39+rand()*.19),depth-1)
    }else if(!depth&&i>0){
     const len=27+46*rand()
     leaf(xx,yy,ag+side*(.34+.78*rand()),len,len*(.14+.1*rand()))
    }
    xp=xx;yp=yy
   }
   if(!depth)leaf(xp,yp,a+bend,46+rand()*22,11)
  }
  branch(0,0,0,320,2)
  f.save();f.globalAlpha=alpha;f.filter='blur('+(fog*leaves.dpr*S).toFixed(1)+'px)'
  f.drawImage(sheet,0,0,W,H)
  f.restore()
 }
 plant(W*.976,-34,S*.96,2.71,5.2,.22)
 plant(W*.95,-92,S*1.4,2.46,11.8,.105)
 plant(W*.035,H*.98,S*1.06,-.74,10.6,.115)
 plant(W*.015,H*.67,S*.7,-1.23,5.6,.10)
}
// Lucian #319. The light pools and pointer inertia use light-theme pigments and vertical glass.
let lightCanvas=null,aimPoint=null,animLight=0,lastLight=0,seconds=1.55
const pigment=['#618fff','#b398ff','#ff987e','#55e3f4','#ffd267']
const blobs=[[.29,.18,.38],[.80,.2,.43],[.66,.85,.39],[.01,.57,.44],[.43,.11,.28]].map(([bx,by,r],i)=>({bx,by,r,ph:i*1.7,sp:.18+i*.03}))
const follower={x:.21,y:.23}
function aurora(el){
 const canvas=node(el,'canvas','jb-lightmap')
 canvas.width=128;canvas.height=90
 lightCanvas=canvas.getContext('2d')
 div(el,'jb-glints')
 div(el,'jb-ripple')
 div(el,'jb-ridge')
 paintAurora(seconds)
}
function paintAurora(t){
 const c=lightCanvas,w=128,h=90
 c.fillStyle='#eefaff';c.fillRect(0,0,w,h)
 blobs.forEach((b,i)=>{
  let x=b.bx+Math.sin(t*b.sp+b.ph)*.108,y=b.by+Math.cos(t*b.sp*.8+b.ph*1.3)*.09
  if(aimPoint){x+=(aimPoint.x-x)*.15;y+=(aimPoint.y-y)*.16}
  if(i===0){x=follower.x;y=follower.y}
  const px=x*w,py=y*h
  const color=pigment[i]
  c.fillStyle=grad(c,[px,py,0,px,py,b.r*w],[[0,color+'ed'],[.45,color+'ad'],[1,color+'00']])
  c.fillRect(0,0,w,h)
 })
}
function lightLoop(now){
 animLight=0
 if(!weather.value||document.hidden||props.quiet||props.scene!=='aura'||!canMove()||!lightCanvas)return
 const dt=Math.min(.1,Math.max(0,(now-lastLight)/1000))
 if(dt>=.034){
  lastLight=now;seconds+=dt
  const aim=aimPoint||{x:.19+Math.sin(seconds*.21)*.15,y:.17+Math.cos(seconds*.17)*.12}
  follower.x+=(aim.x-follower.x)*(1-Math.pow(.04,dt))
  follower.y+=(aim.y-follower.y)*(1-Math.pow(.04,dt))
  paintAurora(seconds)
 }
 animLight=requestAnimationFrame(lightLoop)
}
function refreshLight(){
 if(!canMove()||props.scene!=='aura'||animLight||props.quiet||document.hidden)return
 lastLight=performance.now();animLight=requestAnimationFrame(lightLoop)
}
// Lucian #309. The shoreline and clouds shift at independent rates as the reader changes books.
function drawCoast(base,clouds,islands){
 const {ctx:c,w,h}=base
 const y=.55*h
 c.fillStyle=grad(c,[0,0,0,h],[[0,'#99d4ff'],[.25,'#bce8ff'],[.535,'#eaf9ff'],[.551,'#c0eaff'],[.554,'#6fbbe1'],[.62,'#79cfea'],[.714,'#b6e5ee'],[.821,'#ecf9fc'],[1,'#f6fcff']])
 c.fillRect(0,0,w,h)
 const s=w*.67
 c.fillStyle=grad(c,[w*.18,-h*.04,0,w*.18,-h*.04,s],[[0,'#fffdf5af'],[1,'#fffaff00']])
 c.fillRect(0,0,w,h)
 const rand=seedRandom(782)
 for(let i=0;i<870;i++){
  c.fillStyle='rgba(255,255,255,'+rand()*.48+')'
  c.fillRect(w*rand(),y+.261*h*rand(),w*.032*rand(),.32+rand()*1.1)
 }
 const k=clouds.ctx,W=clouds.w
 const scale=Math.max(.65,Math.min(1.3,w/932))
 function billow(x,y,r,opacity,sx){
  k.save()
  k.translate(x,y);k.scale(scale*sx,scale)
  k.globalAlpha=opacity
  const g=(dx,dy,size,wh,shade)=>{
   k.save();k.scale(1,wh)
   k.fillStyle=grad(k,[dx,dy/wh-size*.22,size*.18,dx,dy/wh,size],[[0,'#fffefbfa'],[.70,shade],[.93,'#f7fbff94'],[1,'#f8fbff00']])
   k.beginPath();k.arc(dx,dy/wh,size+.8,0,Math.PI*2);k.fill()
   k.restore()
  }
  // Each radial gradient already feathers its perimeter. A separate canvas
  // blur per circle allocates hundreds of temporary layers on older WebViews.
  g(0,0,r*1.8,.31,'#fffafece')
  for(let j=0;j<9;j++){
   const dx=(j-4)*.286*r,dy=(.86-Math.abs(dx/r)*.47)*(-.52+rand()*.48)*r
   const z=r*(.28+rand()*.47)*(1-Math.abs(dx/r)*.39)
   g(dx,dy,z,.93,'#fffffff4')
   for(let i=0;i<6;i++){
    const a=rand()*Math.PI
    g(dx+Math.cos(a)*.73*z,dy-Math.sin(a)*.72*z,z*(.19+rand()*.23),.86,'#fbfdffdf')
   }
  }
  k.globalAlpha=opacity*.82
  k.fillStyle=grad(k,[0,-r*.13,0,r*.51],[[0,'#eaf7ff00'],[.62,'#d8ebfdb4'],[1,'#d3ebff00']])
  k.beginPath();k.ellipse(0,.16*r,r*1.9,r*.45,0,0,Math.PI*2);k.fill()
  k.restore()
 }
 billow(.12*W,.39*h,134,.89,1.23)
 billow(.89*W,.295*h,135,.9,1.31)
 billow(.67*W,.228*h,46,.8,1.55)
 billow(.5*W,.085*h,21,.63,1.38)
 billow(.29*W,.186*h,42,.72,1.65)
 const u=islands.ctx,B=islands.w
 function land(left,tone,extent,top,step){
  u.save()
  if(!left){u.translate(B,0);u.scale(-1,1)}
  u.beginPath();u.moveTo(0,y+step)
  for(let x=0;x<=extent*B;x+=2){
   const p=x/(extent*B)
   const wav=.86+.12*Math.sin(7.2*p)+.1*Math.cos(15.1*p)+.04*Math.cos(33*p)+.022*Math.sin(p*51)
   u.lineTo(x,y+step-(1-p)*wav*top-h*rand()*.003)
  }
  u.closePath();u.fillStyle=tone;u.fill();u.restore()
 }
 land(true,'#b6d8ee',.4,.128*h,0)
 land(false,'#a5c9e7',.38,.176*h,1)
 land(true,'#86bdd5',.24,.085*h,6)
 land(false,'#86b9d6',.25,.085*h,10)
 function bird(x,y,s,a){
  u.save();u.translate(x,y);u.scale(s,s);u.rotate(a)
  u.beginPath();u.moveTo(-12,-4)
  u.bezierCurveTo(-5,-4,-1,0,0,1)
  u.bezierCurveTo(3,-4,7,-6.5,13,-6.8)
  u.quadraticCurveTo(4,-4.5,.4,3.2)
  u.quadraticCurveTo(-3.5,-1.2,-12,-4)
  u.fillStyle='#345977b3';u.fill();u.restore()
 }
 bird(B*.532,h*.164,.83*scale,-.13)
 bird(B*.566,h*.135,.52*scale,.19)
 bird(B*.57,h*.186,.425*scale,-.31)
}

</script>
<template><div ref="weather" class="jb-scenery" aria-hidden="true"></div></template>
