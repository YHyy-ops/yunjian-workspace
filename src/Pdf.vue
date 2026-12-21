<script setup>
import {inject,ref,onBeforeUnmount,onMounted,nextTick} from 'vue'
import {ChevronLeft,ChevronRight,ZoomIn,ZoomOut,ScanText,Copy,LoaderCircle,Download,ListTree,X,RotateCw} from 'lucide-vue-next'
import {message} from './api'
const {endpoint,get,store}=inject('workspace')
const props=defineProps({path:String, start:Number, modified:Number})
const emit=defineEmits(['update','toc','toast','outline'])
const count=ref(0), page=ref(1), field=ref('1'), outline=ref([]), zoom=ref(1)
const image=ref(''), loading=ref(true), error=ref(''), text=ref(''), links=ref([]), showText=ref(false)
const scroll=ref(), scrollBody=ref(), textPanel=ref()
let book, pdf, renderer, request, gen=0, startX, startY, lastWidth, timer
function showError(e){
  if(e.name!=='AbortError'&&e.name!=='RenderingCancelledException'){
    error.value=e.name==='PasswordException'?'此 PDF 需要密码，请导出后使用系统阅读器打开。':'无法打开此页，请确认 PDF 完整且不超过 64 MB。'
    loading.value=false
  }
}
async function load(){
  loading.value=true;error.value=''
  const generation=++gen
  request?.abort()
  request=new AbortController()
  try{
    if(book)await book.destroy().catch(()=>{})
    renderer=await import('./pdf-client')
    if(gen!==generation)return
    book=renderer.documentTask(endpoint('pdfFile',props.path,{v:props.modified}))
    const loaded=await book.promise
    if(gen!==generation)return
    pdf=loaded
    count.value=pdf.numPages
    renderer.contents(loaded).then(rows=>{
      if(pdf!==loaded)return
      outline.value=rows;emit('toc',rows)
    }).catch(()=>{})
    go(props.start || get('page:'+props.path,1),true)
  }catch(e){showError(e)}
}
function go(target,force=false){
  const num=Math.floor(Number(target))||page.value
  field.value=String(page.value)
  if(!count.value)return
  const next=Math.min(count.value,Math.max(1,num))
  if(!force && next===page.value && image.value) {if(scroll.value)scroll.value.scrollTop=0;return}
  page.value=next
  field.value=String(next)
  store('page:'+props.path,next)
  emit('update',next)
  render()
}
async function render(improve=false){
  const generation=++gen
  request?.abort()
  request=new AbortController()
  const signal=request.signal
  if(!improve){
    loading.value=true;error.value=''
    text.value='';links.value=[]
    if(scroll.value)scroll.value.scrollTop=scroll.value.scrollLeft=0
    if(textPanel.value)textPanel.value.scrollTop=0
  }
  const path=props.path,num=page.value
  const width=zoom.value>1.35?2400:(window.innerWidth<520?1080:1680)
  lastWidth=width
  renderer.pageDetails(pdf,num).then(data=>{
    if(generation===gen){text.value=data.text;links.value=data.links}
  }).catch(()=>{})
  try{
    const blob=await renderer.renderPage(pdf,num,width,signal)
    if(generation!==gen)return
    const fresh=URL.createObjectURL(blob)
    const old=image.value
    image.value=fresh
    await nextTick()
    if(old) URL.revokeObjectURL(old)
    if(!improve&&scroll.value){
      scroll.value.scrollTop=0
      scroll.value.scrollLeft=(scroll.value.scrollWidth-scroll.value.clientWidth)/2
    }
    loading.value=false
  } catch(e){if(generation===gen&&!improve)showError(e)}
}
async function scale(step){
  const el=scroll.value, prev=zoom.value
  zoom.value=step===0?1:Math.min(3,Math.max(0.65,Math.round((prev+step)*100)/100))
  const ratio=zoom.value/prev
  const centerX=el.scrollLeft+el.clientWidth/2, centerY=el.scrollTop+el.clientHeight/2
  await nextTick()
  el.scrollTop=centerY*ratio-el.clientHeight/2
  el.scrollLeft=centerX*ratio-el.clientWidth/2
  clearTimeout(timer)
  if(zoom.value>1.35&&lastWidth<2400&&!loading.value)timer=setTimeout(()=>render(true),220)
}
function touch(e){
  const t=e.touches[0]
  if(e.touches.length!==1 || zoom.value>1){startX=null;return}
  startX=t.clientX;startY=t.clientY
}
function swipe(e){
  if(startX==null || e.touches.length || window.visualViewport?.scale>1.05)return
  const dx=e.changedTouches[0].clientX-startX, dy=e.changedTouches[0].clientY-startY
  if(Math.abs(dx)>75&&Math.abs(dx)>Math.abs(dy)*2)go(page.value-Math.sign(dx))
  startX=null
}
async function copy(){
  try{await navigator.clipboard.writeText(text.value);emit('toast','已复制本页文字')}
  catch{emit('toast','请长按文字选中并复制')}
}
function key(e){
  if(e.target.closest('input,button,[contenteditable],textarea') || document.querySelector('dialog[open]'))return
  if(e.key==='ArrowLeft')go(page.value-1)
  if(e.key==='ArrowRight')go(page.value+1)
}
onMounted(()=>{load();window.addEventListener('keydown',key)})
onBeforeUnmount(()=>{gen++;clearTimeout(timer);request?.abort();book?.destroy().catch(()=>{});if(image.value)URL.revokeObjectURL(image.value);window.removeEventListener('keydown',key)})
defineExpose({go})
</script>
<template>
 <div class="pdf-layout">
  <section class="pdf-view" aria-label="PDF 阅读器">
    <div class="pdf-scroll" ref="scroll" @touchstart.passive="touch" @touchend.passive="swipe">
      <div class="pdf-rail" :style="{width:(zoom*100)+'%',maxWidth:zoom*884+'px'}" ref="scrollBody">
        <div class="pdf-sheet" v-show="!loading && !error && image">
          <img :src="image || undefined" :alt="'第 '+page+' 页'" draggable="false">
          <button v-for="(link,i) in links" :key="i" class="page-link" :style="{left:link.x*100+'%',top:link.y*100+'%',width:link.w*100+'%',height:link.h*100+'%'}" @click="go(link.page)" :aria-label="'前往第 '+link.page+' 页'"></button>
        </div>
      </div>
    </div>
    <div v-if="error || loading" class="center-state pdf-message">
      <template v-if="error"><p>{{error}}</p><button class="secondary" @click="load"><RotateCw/>重新加载</button><a class="secondary" :href="endpoint('download',path)" download><Download/>导出 PDF</a></template>
      <template v-else><LoaderCircle class="spin"/>载入第 {{page}} 页…</template>
    </div>
    <div class="pdf-text" v-if="showText">
      <div class="dialog-title"><strong>第 {{page}} 页文字</strong>
        <button class="icon" @click="copy" aria-label="复制本页文字" title="复制本页文字" :disabled="!text"><Copy/></button>
        <button class="icon" @click="showText=false" aria-label="关闭文字面板"><X/></button>
      </div>
      <div class="extract" ref="textPanel">{{text || '此页尚未提取到文字。'}}</div>
    </div>
  </section>
  <footer class="pdf-controls">
    <button class="icon" @click="emit('outline')" aria-label="查看 PDF 目录" title="查看 PDF 目录"><ListTree/></button>
    <div class="page-controls">
      <button class="icon" :disabled="page<=1" @click="go(page-1)" aria-label="上一页"><ChevronLeft/></button>
      <input v-model="field" inputmode="numeric" @focus="$event.target.select()" @keydown.enter="$event.target.blur()" @blur="go(field)" aria-label="页码">
      <span>/ {{count||'…'}}</span>
      <button class="icon" :disabled="page>=count" @click="go(page+1)" aria-label="下一页"><ChevronRight/></button>
    </div>
    <div class="page-controls scaler">
      <button class="icon" :disabled="zoom<=0.65" @click="scale(-.2)" aria-label="缩小"><ZoomOut/></button>
      <button class="zoom-value" @click="scale(0)" title="适应宽度">{{Math.round(zoom*100)}}%</button>
      <button class="icon" :disabled="zoom>=3" @click="scale(.2)" aria-label="放大"><ZoomIn/></button>
    </div>
    <button class="icon" :class="{current:showText}" @click="showText=!showText" title="提取本页文字" aria-label="提取本页文字"><ScanText/></button>
  </footer>
 </div>
</template>
