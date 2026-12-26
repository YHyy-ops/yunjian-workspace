<script setup>
import {computed, ref, watch, nextTick} from 'vue'
import {Bookmark, ChevronRight, CircleDot, Crosshair, Search, X, Folder, FolderOpen, ListTree,
  FilePlus2, GitBranch, List, FileSearch} from 'lucide-vue-next'
import FileIcon from './FileIcon.vue'
import Segmented from './Segmented.vue'
import {base,dir} from './api'
import {reveal} from './motion'
import './sidebar.css'

const p=defineProps({files:Array, branch:String, pins:Array, current:String, outline:Array, mode:String,
  active:Number, isPdf:Boolean, online:Boolean, visible:Boolean, overlay:Boolean, dirty:Boolean})
const emit=defineEmits(['sync','toggle','open','create','pin','jump'])
const options=[['files','文件',Folder],['outline','大纲',ListTree]]
const query=ref(''), input=ref(), expanded=ref(new Set()), scroll=ref(), rail=ref(), onlyPins=ref(false)
const margin=ref(), scenic=ref(false)
watch(margin,(el,_,cleanup)=>{
  if(!el)return
  const observer=new ResizeObserver(([{contentRect:b}])=>{scenic.value=b.height>=b.width*.46})
  observer.observe(el)
  cleanup(()=>observer.disconnect())
},{flush:'post'})
const selection=ref(''), following=ref(true)
const tab=computed(()=>selection.value || (p.mode==='read' && p.outline.length?'outline':'files'))
const marks=computed(()=>new Set(p.pins.map(item=>item.path)))
const flat=computed(()=>onlyPins.value||!!query.value.trim())
const indent=computed(()=>p.outline.reduce((n,h)=>Math.min(n,h.level),6))
const sorter = new Intl.Collator('zh-Hans-CN',{numeric:true})
const priority=['src','docs','tests','README.md','LICENSE']
const order = (name) => { const i=priority.indexOf(name);return i===-1?10:i }
const tree=computed(()=>{
  const root={children:new Map()}
  for (const f of p.files){
    let cur=root, prefix=''
    const parts=f.path.split('/')
    for(const name of parts.slice(0,-1)){
      prefix=prefix?prefix+'/'+name:name
      if(!cur.children.has(name))cur.children.set(name,{path:prefix,folder:true,name,children:new Map()})
      cur=cur.children.get(name)
    }
    cur.children.set(base(f.path),{...f,name:base(f.path)})
  }
  return root
})
const result=computed(()=>{
  const key = query.value.toLowerCase().trim().split(/\s+/)
  if(key[0]||onlyPins.value)return (onlyPins.value?p.pins:p.files).filter(f=>key.every(k=>f.path.toLowerCase().includes(k))).map(f=>({...f,name:base(f.path),level:0}))
  const out=[]
  function items(root,level){
    const values=Array.from(root.children.values()).sort((a,b)=>
      Number(!!b.folder)-Number(!!a.folder) || order(a.name)-order(b.name) || sorter.compare(a.name,b.name))
    for (const item of values){
      out.push({...item,level})
      if(item.folder && expanded.value.has(item.path))items(item,level+1)
    }
  }
  items(tree.value,0)
  return out
})
function choose(file){
  if(file.folder){
    if(expanded.value.has(file.path))expanded.value.delete(file.path)
    else expanded.value.add(file.path)
  }else emit('open',file.path)
}
function locateRow(){
  if(!p.visible)return
  const list=scroll.value, item=list?.querySelector('[aria-current]')
  if(!item)return
  // Only the list moves. scrollIntoView would also scroll the soft keyboard's viewport.
  const y=item.offsetTop
  if(y<list.scrollTop||y+item.offsetHeight>list.scrollTop+list.clientHeight){
    list.scrollTop=Math.max(0,y-(list.clientHeight-item.offsetHeight)*.42)
  }
}
function gotoTab(name){
  selection.value=name
  following.value=true
  nextTick(locateRow)
}
function centre(){
  following.value=true
  locateRow()
}
function expandCurrent(){
  let path=dir(p.current)
  while(path){expanded.value.add(path);path=dir(path)}
}
function locate(){
  query.value=''
  onlyPins.value=false
  expandCurrent()
  gotoTab('files')
}
function mark(item){return marks.value.has(item.path)}
function jump(item){
  following.value=true
  emit('jump',item)
}
function search(){locate();nextTick(()=>input.value?.focus())}
function showOutline(){gotoTab('outline')}
function escape(e){
  if(e.isComposing)return
  if(query.value){query.value='';e.stopPropagation()}
  else if(onlyPins.value){onlyPins.value=false;e.stopPropagation()}
}
function focusPanel(){rail.value?.querySelector('[aria-pressed=true]')?.focus({preventScroll:true})}
function trap(e){
  if(!p.overlay)return
  const all=Array.from(rail.value.querySelectorAll('input,button:not(:disabled)')).filter(b=>b.offsetWidth)
  if(e.shiftKey&&e.target===all[0]){e.preventDefault();all.at(-1)?.focus()}
  if(!e.shiftKey&&e.target===all.at(-1)){e.preventDefault();all[0]?.focus()}
}
watch(()=>p.current,()=>{
  query.value=''
  following.value=true
  expandCurrent()
  nextTick(locateRow)
},{immediate:true})
watch(tab,which=>{
  if(!p.visible)return
  following.value=true
  locateRow()
  reveal(scroll.value,which==='files'?-7:7,0,160)
},{flush:'post'})
watch(()=>p.visible,visible=>{
  if(visible){centre();if(p.overlay)focusPanel()}
},{flush:'post'})
watch([query,onlyPins],()=>{if(scroll.value)scroll.value.scrollTop=0})
watch(()=>p.active,()=>{
  if(tab.value==='outline' && following.value)locateRow()
},{flush:'post'})
defineExpose({search,showOutline,locate})
</script>
<template>
  <aside id="navigator" class="sidebar" ref="rail" :role="overlay?'dialog':undefined" :aria-modal="overlay?true:undefined"
    aria-label="侧边栏" @keydown.tab="trap" @keydown.esc="escape">
    <div class="rail-head">
      <Segmented class="rail-tabs" :model-value="tab" :options="options" label="侧边栏内容" @update:model-value="gotoTab"/>
      <button v-if="overlay" class="icon" aria-label="收起侧边栏" @click="emit('toggle')"><X/></button>
    </div>
    <template v-if="tab==='files'">
      <label class="s-search"><Search :size="16"/>
        <input ref="input" placeholder="搜索文件" v-model="query" aria-label="搜索文件" @keydown.enter="!$event.isComposing && query.trim() && result.length && choose(result[0])">
        <button v-if="query" class="icon" @click="query='';input.focus()" aria-label="清空搜索"><X/></button>
      </label>
      <div class="side-label">
        <span class="one-line">{{query.trim()?'找到 '+result.length+' 项':onlyPins?'文件书签':'项目文件'}}</span>
        <button class="icon" :aria-pressed="onlyPins" :aria-label="onlyPins?'查看全部文件':'仅看书签'" :title="onlyPins?'查看全部文件':'仅看书签'" @click="onlyPins=!onlyPins"><Bookmark/></button>
        <button class="icon" title="新建文件" aria-label="新建文件" @click="emit('create')"><FilePlus2/></button>
      </div>
    </template>
    <div v-else class="side-label">
      <span>{{isPdf?'PDF 目录':'文稿大纲'}}</span>
      <button class="icon" :class="{paused:!following}" aria-label="定位当前章节" title="定位当前章节" :disabled="!outline.length" @click="centre"><Crosshair/></button>
    </div>
    <div class="s-scroll" :key="tab" ref="scroll" @wheel.passive="following=false" @touchmove.passive="following=false"
      @pointerdown.self="following=false" @keydown.page-down="following=false" @keydown.page-up="following=false">
      <template v-if="tab==='files'">
        <div v-for="item in result" :key="item.path" class="file-row" :class="{selected:item.path===current}" :style="{'--depth':Math.min(item.level,4)}">
          <button class="tree-row" @click="choose(item)" :title="item.path" :aria-label="item.name"
            :aria-current="item.path===current?'page':undefined" :aria-expanded="item.folder?expanded.has(item.path):undefined">
            <template v-if="item.folder">
              <ChevronRight class="chev" :class="{down:expanded.has(item.path)}" :size="14"/>
              <component :is="expanded.has(item.path)?FolderOpen:Folder" :size="17" class="folder-icon"/>
            </template>
            <FileIcon v-else :file="item" :size="17"/>
            <span class="label-text"><span class="one-line">{{item.name}}</span><small v-if="flat" class="one-line">{{dir(item.path)||'根目录'}}</small></span>
            <i v-if="item.path===current&&dirty" class="dot-mark" title="未保存"></i>
          </button>
          <button v-if="!item.folder" class="icon ribbon" :aria-pressed="mark(item)" :aria-label="(mark(item)?'移除书签 ':'添加书签 ')+item.path"
            :title="mark(item)?'移除书签':'添加书签'" @click="emit('pin',item.path)"><Bookmark/></button>
        </div>
        <div v-if="!result.length" class="side-empty"><FileSearch/>
          {{query.trim()?'没有匹配的文件':onlyPins?'还没有文件书签':'仓库里还没有文件'}}
          <button v-if="onlyPins" @click="onlyPins=false">查看全部文件</button>
        </div>
      </template>
      <template v-else>
        <button v-for="(item,i) in outline" :key="i" class="outline-row" :class="{active:i===active,first:item.level===indent}"
          :style="{'--depth':Math.min(4,item.level-indent)}" :aria-current="i===active?'location':undefined" @click="jump(item)">
          <CircleDot :size="12"/><span>{{item.title}}</span><small v-if="isPdf">{{item.page}}</small>
        </button>
        <div v-if="!outline.length" class="side-empty"><List/>当前文件没有可用大纲<button @click="locate">查看项目文件</button></div>
      </template>
      <div class="margin-art" ref="margin" aria-hidden="true"><i v-if="scenic"></i></div>
    </div>
    <footer class="sidebar-foot">
      <button class="branch" v-if="branch" :title="branch+' · Git 同步'" aria-label="打开分支同步" @click="emit('sync')"><GitBranch :size="15"/><span class="one-line">{{branch}}</span></button>
      <span class="connection" :class="{offline:!online}"><i></i>{{online?'本机可用':'读取失败'}}</span>
    </footer>
  </aside>
</template>
