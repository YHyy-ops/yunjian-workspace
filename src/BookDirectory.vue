<script setup>
import {computed,inject,ref,shallowRef,watch,nextTick} from 'vue'
import {ArrowLeft,ArrowRight,Bookmark,ChevronRight,FileInput,GitBranch,LibraryBig,LoaderCircle,
  Pencil,Plus,RefreshCw,Search,SwatchBook,X} from 'lucide-vue-next'
import {base,dir,routeTo,size} from './api'
import {two,timeAgo} from './books'
import BookCover from './BookCover.vue'
import Favorite from './Favorite.vue'
import FileIcon from './FileIcon.vue'
import {reveal} from './motion'
import './directory.css'

const props=defineProps({
  book:Object, files:Array, last:String, badges:Object, loading:Boolean, busy:Boolean, error:String
})
const emit=defineEmits(['home','cover','git','open','resume','new','import','refresh','error'])
const {api,endpoint}=inject('workspace')
const page=ref('docs'), query=ref(''), searching=ref(false), input=ref(), scroller=ref(), limit=ref(100)
const previews=shallowRef({}), failed=ref(new Set())
const docs=computed(()=>props.files.filter(f=>f.kind!=='image'))
const pictures=computed(()=>props.files.filter(f=>f.kind==='image'))
const picturesByPath=computed(()=>new Map(pictures.value.map(f=>[f.path,f])))
const lastFile=computed(()=>props.files.find(f=>f.path===props.last))
const filtered=computed(()=>{
  const q=query.value.trim().toLowerCase()
  if(q) return props.files.filter(f=>f.path.toLowerCase().includes(q))
  return page.value==='docs'?docs.value:pictures.value
})
const visible=computed(()=>filtered.value.slice(0,limit.value))
const samples=computed(()=>visible.value.filter(f=>f.kind==='md').slice(0,24).map(f=>f.path))
const changes=computed(()=>Object.keys(props.badges).length)
const isGrid=computed(()=>page.value==='images'&&!query.value.trim())
function toggleSearch(){
  searching.value=!searching.value
  if(searching.value)nextTick(()=>input.value?.focus())
  else query.value=''
}
function open(file,edit=false){
  if(!props.busy)emit('open',file,edit)
}
function info(file) {
  const text=previews.value[file.path]
  const parts=(text||'').split(/\r?\n/).map(x=>x.trim())
  const excerpt=parts.find(x=>x && !/^(?:#|!|<|---|\x60\x60\x60)/.test(x))?.replace(/^>\s*|[*_~]/g,'')
  return dir(file.path)||excerpt||size(file.size)
}
function thumb(file) {
  if(failed.value.has(file.path))return null
  let img=file
  if(file.kind!=='image') {
    const link=previews.value[file.path]?.match(/!\[[^\]\n]*\]\(\s*(?:<([^>\n]+)>|([^\s)\n]+))/)
    if (!link) return null
    const route=routeTo(link[1]||link[2],file.path)
    img=picturesByPath.value.get(route?.path)
  }
  // Thumbnails are resolved only within this project. No remote requests.
  if(!img||img.size>8*1024*1024)return null
  return endpoint('image',img.path,{v:img.modified})
}
function changePage(next){
  if(page.value===next && !query.value)return
  query.value=''
  page.value=next
  nextTick(()=>reveal(scroller.value,next==='docs'?-9:9,0,165))
}
function back(){
  if(searching.value){toggleSearch();return true}
  return false
}
defineExpose({toggleSearch,back})
watch([page,query],()=>{
  limit.value=100
  if(scroller.value)scroller.value.scrollTop=0
})
watch(samples,(paths,_,clean)=>{
  previews.value={}
  if(!paths.length)return
  const controller=new AbortController()
  const timer=setTimeout(async()=>{
    try { previews.value=await api('excerpts',{},{paths},controller.signal) }
    catch { /* File icons and sizes are always available. */ }
  },130)
  clean(()=>{clearTimeout(timer);controller.abort()})
},{immediate:true})
</script>

<template>
  <main class="book-directory" :aria-busy="busy">
    <header class="chapter-bar">
      <button class="jb-icon" aria-label="返回我的仓库" @click="emit('home')"><ArrowLeft/></button>
      <button class="shelf-link" @click="emit('home')"><LibraryBig :size="16"/>书架</button>
      <span class="shelf-divider">/</span>
      <strong class="one-line">{{book.repo.name}}</strong>
      <span class="jgrow"></span>
      <button class="jb-icon" aria-label="搜索文件" @click="toggleSearch"><Search/></button>
      <button class="jb-sub jb-gitkey" aria-label="Git 同步" :disabled="busy" @click="emit('git')"><GitBranch/>Git<span v-if="changes" class="jb-num has">{{changes>=1500?'1500+':changes}}</span></button>
      <button class="jb-action add-document" aria-label="新建文档" :disabled="busy" @click="emit('new')"><Plus/><span>新建文档</span></button>
    </header>
    <div class="directory-body">
      <aside class="directory-cover">
        <button class="folio" aria-label="更换书籍封面" @click="emit('cover',book)"><BookCover :book="book"/></button>
        <div class="directory-meta">
          <div class="dir-title"><h1 class="one-line" :title="book.repo.fullName">{{book.repo.name}}</h1><Favorite :book="book" @error="emit('error',$event)"/></div>
          <div class="dir-branch"><GitBranch :size="15"/><span class="one-line">{{book.repo.branch}}</span> · {{files.length}} 个文件</div>
          <button class="change-cover" @click="emit('cover',book)"><SwatchBook :size="16"/>更换封面</button>
        </div>
      </aside>
      <section class="contents">
        <div class="contents-head">
          <template v-if="searching">
            <Search :size="17"/><input ref="input" placeholder="搜索文件名或路径" aria-label="文件名或路径" v-model="query" @keydown.esc="toggleSearch" @keydown.enter="visible[0]&&open(visible[0])">
            <span class="jmono">{{filtered.length}}</span><button class="jb-icon" aria-label="关闭搜索" @click="toggleSearch"><X/></button>
          </template>
          <template v-else>
            <h2>目录</h2><span class="jgrow"></span>
            <button v-for="[key,label,count] in [['docs','文档',docs.length],['images','图片',pictures.length]]" :key="key"
              :aria-pressed="key===page" @click="changePage(key)">{{label}} <small>{{two(count)}}</small></button>
          </template>
        </div>
        <div class="directory-scroll" ref="scroller" :class="{'photo-index':isGrid&&visible.length}">
          <div v-if="error" class="dir-empty" role="alert">{{error}}<button class="jb-sub" @click="emit('refresh')">重新载入</button></div>
          <div v-else-if="!visible.length" class="dir-empty">
            <LoaderCircle class="spin" v-if="loading"/>
            <template v-else>{{query?'没有找到匹配的文件':isGrid?'还没有图片':'还没有文档'}}
              <button v-if="!query&&!isGrid" class="jb-sub" @click="emit('new')"><Plus/>新建文档</button>
              <button v-if="!query" class="jb-sub" @click="emit('import')"><FileInput/>从平板导入文件</button>
            </template>
          </div>
          <div v-for="(file,i) in visible" :key="file.path" class="dir-row">
            <button class="file-entry" :aria-label="file.path" :title="file.path" :disabled="busy" @click="open(file)">
              <span v-if="!isGrid" class="dir-index">{{two(i+1)}}</span>
              <span class="dir-thumb">
                <img v-if="thumb(file)" :src="thumb(file)" loading="lazy" decoding="async" alt="" @error="failed.add(file.path)">
                <FileIcon v-else :file="file" :size="19"/>
              </span>
              <span class="entry-copy">
                <span class="dir-name"><b class="one-line">{{base(file.path)}}</b>
                  <small v-if="badges[file.path]" class="change-flag" :data-status="badges[file.path]">{{badges[file.path]}}</small>
                </span>
                <span v-if="!isGrid" class="entry-description one-line">{{info(file)}}</span>
              </span>
              <time v-if="!isGrid" :class="{last:file.path===last}">{{file.path===last?'上次打开':timeAgo(file.modified)}}</time>
            </button>
            <button v-if="file.writable" class="jb-icon edit-entry" :aria-label="'编辑 '+file.path" :disabled="busy" @click="open(file,true)"><Pencil/></button>
            <ChevronRight v-else-if="!isGrid" class="open-mark" :size="16"/>
          </div>
          <button v-if="limit<filtered.length" class="jb-sub reveal-files" @click="limit+=100">显示更多</button>
        </div>
        <footer class="directory-foot">
          <button class="jb-icon" aria-label="从平板导入文件" title="从平板导入文件" @click="emit('import')"><FileInput/></button>
          <button class="jb-icon" aria-label="刷新文件列表" @click="emit('refresh')" :disabled="loading"><RefreshCw :class="{spin:loading}"/></button>
          <Bookmark v-if="lastFile" class="bookmark" :size="16"/>
          <span class="one-line">{{lastFile?base(last):''}}</span>
          <span class="jgrow"></span>
          <button v-if="files.length" class="jb-action" :disabled="busy" @click="emit('resume')">{{lastFile?(lastFile.writable&&!book.resumeReading?'继续编辑':'继续阅读'):'打开文档'}}<ArrowRight/></button>
        </footer>
      </section>
    </div>
  </main>
</template>
