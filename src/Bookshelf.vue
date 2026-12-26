<script setup>
import {computed, ref, onBeforeUnmount, onMounted, watch} from 'vue'
import {
  ArrowRight, BookOpen, BookPlus, ChevronDown, ChevronLeft, ChevronRight, GitBranch,
  LayoutGrid, LibraryBig, List, LoaderCircle, Plus, Search, Star, SwatchBook, TriangleAlert
} from 'lucide-vue-next'
import {base, get, scope, store} from './api'
import {two,timeAgo} from './books'
import Segmented from './Segmented.vue'
import ScenePicker from './ScenePicker.vue'
import BookCover from './BookCover.vue'
import Favorite from './Favorite.vue'
import {reveal as glide} from './motion'
import './shelf.css'

const props=defineProps({away:Boolean,activeId:String,books:Array,scene:String,loaded:Boolean,failure:String,downloading:Boolean})
const emit=defineEmits(['visit','cover','scene','drift','show','search','retry','add','notice'])
const tabs=[['shelf','书架'],['stars','收藏'],['recent','最近']]
const filter=ref('shelf'), grid=ref(!!get('grid')), focus=ref(get('recent-project'))
const library=ref(), track=ref(), width=ref(0), height=ref(0), reveal=ref(32)
const starred=computed(()=>props.books.filter(b=>b.favorite))
const recent=computed(()=>props.books.filter(b=>b.visited||b.last).sort((a,b)=>b.visited-a.visited))
const list=computed(()=>filter.value==='stars'?starred.value:filter.value==='recent'?recent.value:props.books)
const index=computed(()=>Math.max(0,list.value.findIndex(b=>b.repo.id===focus.value)))
const book=computed(()=>list.value[index.value])
const shelved=computed(()=>filter.value!=='recent'&&!grid.value)
const heading=computed(()=>({shelf:'我的书架',stars:'我的收藏',recent:'最近打开'})[filter.value])
function open(target,mode='directory'){
  if(target)emit('visit',target.repo,mode)
}
function select(b){
  if(performance.now()<ignoreClick)return
  if(b===book.value)open(b)
  else focus.value=b.repo.id
}
function step(direction) {
  if(list.value.length<2)return
  focus.value=list.value[(index.value+direction+list.value.length)%list.value.length].repo.id
}
function keyboard(e) {
  if(props.away||e.defaultPrevented||document.querySelector('dialog[open]')||!shelved.value||e.altKey||e.ctrlKey||e.metaKey)return
  if(e.key==='ArrowLeft'||e.key==='ArrowRight') {
    e.preventDefault()
    step(e.key==='ArrowLeft'?-1:1)
  }
}
let pointer, ignoreClick=0
function down(e) {
  if(!e.isPrimary||e.button!==0){pointer=null;return}
  pointer={x:e.clientX,y:e.clientY,id:e.pointerId}
  e.target.setPointerCapture(e.pointerId)
}
function up(e) {
  if(!pointer||pointer.id!==e.pointerId)return
  const dx=e.clientX-pointer.x,dy=e.clientY-pointer.y
  pointer=null
  if(Math.abs(dx)>36&&Math.abs(dx)>Math.abs(dy)*1.4) {
    ignoreClick=performance.now()+340
    step(dx>0?-1:1)
  }
}
let resize, restoreMotion
onMounted(()=>window.addEventListener('keydown',keyboard))
onBeforeUnmount(()=>{resize?.disconnect();cancelAnimationFrame(restoreMotion);window.removeEventListener('keydown',keyboard)})
watch(track,el=>{
  resize?.disconnect()
  if(!el)return
  function measure(){
    if(width.value===el.clientWidth && height.value===el.clientHeight)return
    // Rotation and split-screen resizing should not animate books through the edge of the screen.
    el.classList.add('resizing')
    width.value=el.clientWidth
    height.value=el.clientHeight
    cancelAnimationFrame(restoreMotion)
    restoreMotion=requestAnimationFrame(()=>{
      restoreMotion=requestAnimationFrame(()=>el.classList.remove('resizing'))
    })
  }
  resize=new ResizeObserver(measure)
  resize.observe(el)
  measure()
},{flush:'post'})
watch(()=>props.activeId,id=>{
  if(id)focus.value=id
})
watch([grid,filter],()=>{
  reveal.value=32
  store('grid',grid.value)
})
watch([grid,filter],()=>{
  if(props.away)return
  const body=library.value?.querySelector('.jb-exhibit,.jb-gridwall,.jb-historylist,.jb-zero')
  glide(body,0,7,205)
  glide(library.value?.querySelector('.jb-summary'),0,4,180)
},{flush:'post'})
watch([book,shelved,list,()=>props.away],([b,on,items,away],_,cleanup)=>{
  emit('drift',items.length>1?index.value/(items.length-1)-.43:0)
  if(away||!b||!on)return
  // Don't send thousands of file records to the WebView for two counts.
  let valid=true
  const timer=setTimeout(async()=>{
    const {api}=scope(b.repo)
    try {
      const {count,changes}=await api('shelf')
      if(!valid)return
      b.count=count
      b.changes=changes
    } catch { /* Directory and Git show actionable errors if opened. */ }
  },210)
  cleanup(()=>{valid=false;clearTimeout(timer)})
},{immediate:true})

const thickness=[1,1.07,1,.96,1.04,.98,.93,1.03]
const heights=[1,.945,.947,.979,.97,.911,.932,.956]
const slots=computed(()=>{
  const w=width.value,h=height.value
  if(!w||!h)return []
  const cap=w<445?3:w<640?5:8
  const start=Math.max(0,Math.min(list.value.length-cap,index.value-Math.floor(cap/2)))
  const show=list.value.slice(start,start+cap)
  const spacing=Math.round(Math.min(10,Math.max(5,w*.008)))
  const room=w-spacing*(show.length-1)
  const ratio=cap===3?.695:.744
  const total=show.reduce((n,b)=>n+(b===book.value?0:thickness[b.cover]),0)
  const cw=Math.min(h*ratio,w*(show.length===1?.79:cap===3?.625:cap===5?.50:.416),460)
  const ch=Math.min(h,cw/.59,620)
  const sw=Math.min(cap===3?65:cap===5?90:106,ch*.315,(room-cw)/(total||1))
  let x=(room-cw-sw*total)/2
  return show.map(b=>{
    const selected=b===book.value
    const wide=selected?cw:sw*thickness[b.cover]
    const style={
      '--fw':cw+'px','--sw':sw*thickness[b.cover]+'px','--pos':x+'px',
      '--tall':(selected?ch:ch*.963*heights[b.cover])+'px','--wide':wide+'px'
    }
    x+=wide+spacing
    return {b,selected,style}
  })
})
</script>
<template>
  <main ref="library" class="jb-library" :data-layout="shelved?'shelf':'grid'">
    <header class="yb-top jb-mainbar">
      <button class="jb-brand" aria-label="云笺设置与更新" title="设置与更新" @click="emit('show','settings')">
        <img src="/logo.svg" alt="">云笺<ChevronDown class="jb-down"/>
      </button>
      <Segmented class="jb-home-tabs" v-model="filter" label="浏览仓库" :options="tabs"/>
      <span class="jgrow"></span>
      <button class="jb-find" aria-label="搜索仓库或文件" @click="emit('search',book?.repo)">
        <Search/><span class="jb-button-title">搜索仓库或文件</span><kbd>Ctrl K</kbd>
      </button>
      <button class="jb-icon jb-add" :aria-label="downloading?'查看进度':'添加仓库'" @click="emit('add')">
        <LoaderCircle v-if="downloading" class="spin"/><Plus v-else/>
      </button>
    </header>
    <div v-if="failure" class="shelf-error" role="alert"><TriangleAlert :size="17"/>{{failure}}<button @click="emit('retry')">重试</button></div>
    <div class="jb-shelfheading">
      <h1>{{heading}}</h1>
      <span v-if="list.length" class="jb-index jmono">{{shelved?two(index+1)+' / ':''}}{{two(list.length)}}</span>
      <span class="jgrow"></span>
      <ScenePicker :class="{'above-books':shelved&&book}" :scene="scene" @scene="emit('scene',$event)"/>
      <template v-if="filter!=='recent'&&book">
        <button class="jb-icon jb-layout" :aria-label="grid?'切换为书架':'切换为网格'" @click="grid=!grid">
          <LibraryBig v-if="grid"/><LayoutGrid v-else/>
        </button>
        <template v-if="shelved&&list.length>1">
          <span class="jb-separator"></span>
          <button class="jb-icon jb-prev" aria-label="上一本" @click="step(-1)"><ChevronLeft/></button>
          <button class="jb-icon jb-next" aria-label="下一本" @click="step(1)"><ChevronRight/></button>
        </template>
      </template>
    </div>
    <section v-if="!book" class="jb-zero">
      <LoaderCircle v-if="!loaded" class="spin"/>
      <template v-else-if="filter==='stars'"><Star/>收藏的仓库会放在这里<button class="jb-sub" @click="filter='shelf'">返回书架</button></template>
      <template v-else-if="filter==='recent'"><BookOpen/>还没有打开过仓库<button class="jb-sub" @click="filter='shelf'">返回书架</button></template>
      <template v-else><BookPlus/>给书架添上第一本书<button class="jb-action" @click="emit('add')"><Plus/>添加仓库</button>
        <button class="jb-sub" @click="emit('search')">浏览 GitHub 仓库</button>
      </template>
    </section>
    <template v-else-if="shelved">
      <section class="jb-exhibit" aria-label="本机仓库" @pointerdown="down" @pointerup="up" @pointercancel="pointer=null">
        <div class="jb-collection" ref="track">
          <button v-for="{b,selected,style} in slots" :key="b.repo.id" class="jb-unit" :data-book="selected?b.repo.id:undefined" :style="style" :title="b.repo.fullName"
            :aria-label="(selected?'打开目录 ':'选中 ')+b.repo.fullName" :aria-pressed="selected" @click="select(b)">
            <span class="jb-hardware">
              <BookCover :book="b" spine/>
              <span class="jb-plate"><BookCover :book="b"/></span>
            </span>
          </button>
        </div>
        <div class="jb-plinth"><div class="jb-film"></div></div>
      </section>
      <footer class="jb-summary">
        <div class="jb-about">
          <div class="jb-title">
            <h2 class="one-line" :title="book.repo.fullName" aria-live="polite">{{book.repo.name}}</h2>
            <Favorite :book="book" @error="emit('notice',$event)"/>
            <button class="jb-icon jb-dress" aria-label="更换封面" @click="emit('cover',book)"><SwatchBook/></button>
            <ScenePicker :scene="scene" @scene="emit('scene',$event)"/>
          </div>
          <div class="jb-meta">
            <GitBranch/><span class="one-line">{{book.repo.branch||'本机'}}</span>
            <template v-if="book.count!==null"><i class="jb-dot"></i>{{book.count}} 个文件</template>
            <i class="jb-dot"></i><span class="one-line">{{timeAgo(book.visited)||book.repo.owner||'本地仓库'}}</span>
          </div>
        </div>
        <div class="jb-acts">
          <button class="jb-sub jb-gitkey" aria-label="Git 同步" @click="open(book,'git')"><GitBranch/>Git<span class="jb-num has" v-if="book.changes">{{book.changes>=1500?'1500+':book.changes}}</span></button>
          <button class="jb-sub jb-toc" @click="open(book)"><List/>目录</button>
          <button class="jb-action jb-resume" @click="open(book,'resume')">{{book.last?(book.resumeReading?'继续阅读':'继续编辑'):'打开仓库'}}<ArrowRight/></button>
        </div>
      </footer>
    </template>
    <section v-else-if="filter==='recent'" class="jb-historylist">
      <button v-for="b in list.slice(0,reveal)" :key="b.repo.id" class="jb-lastfile" @click="open(b,'resume')">
        <span class="jb-slab"><BookCover :book="b" mini/></span>
        <span class="jgrow"><b class="one-line">{{b.last?base(b.last):b.repo.name}}</b><span class="jb-lastlabel one-line">{{b.repo.fullName}}</span></span>
        <time>{{timeAgo(b.visited)}}</time><ChevronRight/>
      </button>
      <button class="jb-sub" v-if="reveal<list.length" @click="reveal+=32">显示更多</button>
    </section>
    <section v-else class="jb-gridwall">
      <button v-for="b in list.slice(0,reveal)" :key="b.repo.id" class="jb-gridcard" :data-book="b.repo.id" @click="open(b)">
        <span class="jb-wallcover"><BookCover :book="b"/></span>
        <span class="jb-wallline"><Star v-if="b.favorite"/><b class="one-line">{{b.repo.name}}</b></span>
      </button>
      <button class="jb-sub" v-if="reveal<list.length" @click="reveal+=32">显示更多</button>
    </section>
  </main>
</template>
