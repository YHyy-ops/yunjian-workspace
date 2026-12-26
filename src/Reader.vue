<script setup>
import {ref,watch,onMounted,onBeforeUnmount,nextTick} from 'vue'
import {canMove,tween} from './motion'
import WordBody from './WordBody.vue'
const p=defineProps({html:String, term:String, word:Object})
const emit=defineEmits(['open','move','count','toast','progress'])
const scroller=ref(),article=ref()
let points=[], targets=new Map(), marks=[], index=0, observer, frame, lastY=-1
let percent=null
function report(box){
  if(!box?.clientHeight)return
  const travel=box.scrollHeight-box.clientHeight
  const next=travel>1?Math.max(0,Math.min(100,Math.round(100*box.scrollTop/travel))):null
  if(percent!==next){percent=next;emit('progress',next)}
}
function measure(){
  const box=scroller.value, root=article.value
  if(!box?.clientWidth || !root)return
  const offset=box.scrollTop-box.getBoundingClientRect().top
  points=Array.from(root.querySelectorAll('[data-line]')).filter(el=>el.getClientRects().length)
    .map(el=>({el,line:+el.dataset.line,h:el.offsetHeight,y:Math.round(el.getBoundingClientRect().top+offset)}))
  report(box)
  targets=new Map(Array.from(root.querySelectorAll('[data-target]')).map(el=>[el.dataset.target,el]))
}
function scrollLine(){
  const top=(scroller.value?.scrollTop||0)+32
  let point=points[0]
  for(const x of points){
    if(x.y>top)break
    point=x
  }
  return point?.line||1
}
function scroll(){
  cancelAnimationFrame(frame)
  frame=requestAnimationFrame(()=>{
    const top=scroller.value?.scrollTop
    report(scroller.value)
    if(lastY!==top){lastY=top;emit('move',scrollLine())}
  })
}
function scrollTo(el){
  if(!el || !scroller.value)return false
  for(let d=el.closest('details');d;d=d.parentElement?.closest('details'))d.open=true
  const s=scroller.value
  const y=el.getBoundingClientRect().top-s.getBoundingClientRect().top+s.scrollTop-24
  s.scrollTop=Math.max(0,y)
  return true
}
// A paragraph anchor survives reflow (font, drawer, rotation and mode
// changes). Keep the fractional offset for paragraphs taller than a screen.
function position(){
  const box=scroller.value
  if(!box?.clientWidth)return
  if(box.scrollTop<2)return {line:1,top:true}
  const line=scrollLine()
  const point=points.find(row=>row.line===line)
  if(!point)return
  const offset=box.scrollTop-point.y
  return {line,offset,portion:offset/Math.max(1,point.h)}
}
function restore(at){
  const box=scroller.value
  if(!at||!box?.clientWidth)return
  measure()
  if(at.top){box.scrollTop=0;return}
  const point=points.find(row=>row.line===at.line)
  if(!point)return
  box.scrollTop=point.y+(at.offset>0?at.portion*point.h:at.offset)
}
function jump(line,highlight=false){
  const box=scroller.value
  if(!box?.clientWidth)return
  measure()
  let at=points[0]
  for(const x of points){
    if(x.line>line)break
    at=x
  }
  const top=line<=1?0:Math.max(0,(at?.y||0)-20)
  if(!highlight){box.scrollTop=top;return}
  // A short smooth scroll is enough for nearby headings. Distant jumps land
  // immediately, with the same visual cue, without a long animated scroll.
  const near=Math.abs(top-box.scrollTop)<box.clientHeight*1.2
  box.scrollTo({top,behavior:near&&canMove()?'smooth':'auto'})
  tween(at?.el,[{backgroundColor:'#427cff30'},{backgroundColor:'#427cff00'}],820)
}
function follow(line){
  const box=scroller.value
  if(!box?.clientWidth || !line)return
  measure()
  let point=points[0]
  for(const row of points){
    if(row.line>line)break
    point=row
  }
  if(!point)return
  const y=point.y, h=point.el.offsetHeight
  if(y<box.scrollTop+4 || (y+h>box.scrollTop+box.clientHeight-18 && h<box.clientHeight)){
    box.scrollTop=Math.max(0,y-Math.min(box.clientHeight*0.42, Math.max(16,box.clientHeight-h-22)))
  }
}
function anchor(name){
  measure()
  const el=targets.get(name)||Array.from(targets.values()).find(el=>el.dataset.target.replace(/\s+/g,'-').toLowerCase()===name.toLowerCase())
  if(!scrollTo(el))return null
  return Number(el.dataset.line||el.nextElementSibling?.dataset.line||1)
}
function click(e){
  const picture=e.target.closest('img[data-image]')
  if(picture){
    e.preventDefault()
    emit('open',picture.dataset.image,'')
    return
  }
  const link=e.target.closest('a')
  if(!link||link.target==='_blank')return
  e.preventDefault()
  if(link.dataset.path)emit('open',link.dataset.path,link.dataset.anchor||'')
  else emit('toast','该链接无法打开')
}
function clearMarks(){
  const parents=new Set()
  for(const group of marks)for(const m of group){
    if(m.isConnected){
      const parent=m.parentNode
      m.replaceWith(document.createTextNode(m.textContent))
      parents.add(parent)
    }
  }
  for(const parent of parents)parent.normalize()
  marks=[]
}
function selectMatch(direction=0,scroll=true){
  if(!marks.length){emit('count',0,0);return}
  for(const mark of marks[index]||[])mark.classList.remove('match-now')
  index=(index+marks.length+direction)%marks.length
  for(const mark of marks[index])mark.classList.add('match-now')
  if(scroll)scrollTo(marks[index][0])
  emit('count',index+1,marks.length)
}
// A Word match may start in regular text and end in another run (e.g. bold).
// Wrap each piece independently so clearing the marks preserves the formatting.
function markGroup(nodes,rex){
  const text=nodes.map(n=>n.nodeValue).join('')
  const hits=[]
  for(const hit of text.matchAll(rex)){
    const group=[]
    hits.push({start:hit.index,end:hit.index+hit[0].length,group})
    marks.push(group)
    if(marks.length===2500)break
  }
  let offset=0,i=0
  for(const node of nodes){
    if(i>=hits.length)break
    const stop=offset+node.length
    if(hits[i].start<stop&&node.length){
      const frag=document.createDocumentFragment()
      let start=0
      while(i<hits.length&&hits[i].start<stop){
        const hit=hits[i]
        const a=Math.max(0,hit.start-offset),b=Math.min(node.length,hit.end-offset)
        if(start<a)frag.append(node.nodeValue.slice(start,a))
        const mark=document.createElement('mark')
        mark.textContent=node.nodeValue.slice(a,b)
        hit.group.push(mark)
        frag.append(mark)
        start=b
        if(hit.end>stop)break
        i++
      }
      if(start<node.length)frag.append(node.nodeValue.slice(start))
      node.replaceWith(frag)
    }
    offset=stop
  }
}
function mark(findFirst=true){
  if(!article.value)return
  clearMarks()
  index=0
  if(p.term){
    const root=article.value
    const walker=document.createTreeWalker(root,NodeFilter.SHOW_TEXT)
    const groups=new Map()
    let node
    while((node=walker.nextNode())){
      if(node.parentElement.closest('.katex,.anchor'))continue
      const owner=p.word ? node.parentElement.closest('p,h1,h2,h3,h4,h5,h6,td')||node : node
      if(!groups.has(owner))groups.set(owner,[])
      groups.get(owner).push(node)
    }
    const rex=new RegExp(p.term.replace(/[.*+?^${}()|[\]\\]/g,'\\$&'),'giu')
    for(const nodes of groups.values()){
      markGroup(nodes,rex)
      if(marks.length>=2500)break
    }
  }
  selectMatch(0,findFirst)
  measure()
}
watch(()=>p.html,async()=>{
  await nextTick()
  mark(false)
})
watch(()=>p.term,()=>mark(true),{flush:'post'})
onMounted(()=>{
  observer=new ResizeObserver(measure)
  observer.observe(article.value)
  observer.observe(scroller.value)
  mark()
})
onBeforeUnmount(()=>{observer?.disconnect();cancelAnimationFrame(frame)})
defineExpose({jump,position,restore,anchor,follow,scrollLine,measure,selectMatch,
  y:()=>scroller.value?.scrollTop||0,setY:y=>{if(scroller.value)scroller.value.scrollTop=y}})
</script>
<template>
  <div class="reading-view" ref="scroller" tabindex="0" :aria-label="word?'Word 阅读区':'文稿阅读区'" @scroll.passive="scroll">
    <slot/>
    <article v-if="word" class="paper word-paper" ref="article" @load.capture="measure">
      <WordBody :doc="word"/>
    </article>
    <article v-else class="paper" ref="article" v-html="html" @click="click" @load.capture="measure" @toggle.capture="measure"></article>
  </div>
</template>
