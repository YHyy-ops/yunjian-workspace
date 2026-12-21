<script setup>
import {ref,watch,onMounted,onBeforeUnmount,nextTick} from 'vue'
const p=defineProps({html:String, term:String})
const emit=defineEmits(['open','move','count','toast'])
const scroller=ref(),article=ref()
let points=[], targets=new Map(), marks=[], index=0, observer, frame, lastY=-1
function measure(){
  const box=scroller.value, root=article.value
  if(!box?.clientWidth || !root)return
  const offset=box.scrollTop-box.getBoundingClientRect().top
  points=Array.from(root.querySelectorAll('[data-line]')).filter(el=>el.getClientRects().length)
    .map(el=>({el,line:+el.dataset.line,y:Math.round(el.getBoundingClientRect().top+offset)}))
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
function jump(line){
  if(!scroller.value)return
  measure()
  if(line<=1){scroller.value.scrollTop=0;return}
  let at=points[0]
  for(const x of points){
    if(x.line>line)break
    at=x
  }
  if(at)scroller.value.scrollTop=Math.max(0,at.y-20)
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
  for(const m of marks){
    if(m.isConnected){
      const parent=m.parentNode
      m.replaceWith(document.createTextNode(m.textContent))
      parent.normalize()
    }
  }
  marks=[]
}
function selectMatch(direction=0,scroll=true){
  if(!marks.length){emit('count',0,0);return}
  marks[index]?.classList.remove('match-now')
  index=(index+marks.length+direction)%marks.length
  marks[index].classList.add('match-now')
  if(scroll)scrollTo(marks[index])
  emit('count',index+1,marks.length)
}
function mark(findFirst=true){
  if(!article.value)return
  clearMarks()
  index=0
  if(p.term){
    const root=article.value
    const walker=document.createTreeWalker(root,NodeFilter.SHOW_TEXT)
    const nodes=[]
    let node
    while((node=walker.nextNode()))if(!node.parentElement.closest('.katex,.anchor'))nodes.push(node)
    const rex=new RegExp(p.term.replace(/[.*+?^${}()|[\]\\]/g,'\\$&'),'giu')
    for(const node of nodes){
      const matches=[...node.nodeValue.matchAll(rex)]
      if(!matches.length)continue
      const frag=document.createDocumentFragment()
      let offset=0
      for (const m of matches){
        frag.append(node.nodeValue.slice(offset,m.index))
        const mark=document.createElement('mark')
        mark.textContent=m[0];marks.push(mark);frag.append(mark)
        offset=m.index+m[0].length
      }
      frag.append(node.nodeValue.slice(offset));node.replaceWith(frag)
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
  mark()
})
onBeforeUnmount(()=>{observer?.disconnect();cancelAnimationFrame(frame)})
defineExpose({jump,anchor,follow,scrollLine,measure,selectMatch,
  y:()=>scroller.value?.scrollTop||0,setY:y=>{if(scroller.value)scroller.value.scrollTop=y}})
</script>
<template>
  <div class="reading-view" ref="scroller" tabindex="0" aria-label="文稿阅读区" @scroll.passive="scroll">
    <article class="paper" ref="article" v-html="html" @click="click" @load.capture="measure" @toggle.capture="measure"></article>
  </div>
</template>
