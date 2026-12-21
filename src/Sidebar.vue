<script setup>
import {computed, ref, watch, nextTick} from 'vue'
import {FolderGit2, ChevronsUpDown, Moon, Sun, ChevronDown, Search, X, ChevronRight, PanelLeftClose, Folder, FolderOpen, ListTree, Pin, FilePlus2, RotateCw, CircleHelp, GitBranch, List, FileSearch, Files} from 'lucide-vue-next'
import FileIcon from './FileIcon.vue'
import {base,dir} from './api'
const p=defineProps({project:Object, dark:Boolean, files:Array, branch:String, pins:Array, current:String, outline:Array,
  active:Number, isPdf:Boolean, online:Boolean, visible:Boolean, refreshBusy:Boolean, dirty:Boolean})
const emit=defineEmits(['home','sync','switcher','theme','toggle','open','refresh','create','help','jump'])
const query=ref(''), tab=ref('files'), input=ref(null), expanded=ref(new Set()), scroll=ref()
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
  if(key[0])return p.files.filter(f=>key.every(k=>f.path.toLowerCase().includes(k))).map(f=>({...f,name:base(f.path),level:0}))
  const out=[]
  function items(root,level){
    const values=Array.from(root.children.values()).sort((a,b)=>
      Number(!!b.folder)-Number(!!a.folder) || order(a.name)-order(b.name) || sorter.compare(a.name,b.name))
    for (const item of values){
      const version=item.name.match(/[_ -](V[\d.]*\d)(?:\.(?:md|pdf))?$/i)
      out.push({...item,level,release:version?.[1]||'',short:version?item.name.slice(0,version.index):item.name})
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
function gotoTab(name){
  tab.value=name
  nextTick(()=>{
    const active=scroll.value?.querySelector('.outline-row.active')
    if (active) active.scrollIntoView({block:'nearest'})
  })
}
watch(()=>p.current,()=>{query.value=''; if(!p.isPdf && !p.current.endsWith('.md')) tab.value='files'})
watch(()=>p.active,()=>{
  if(tab.value==='outline' && p.visible) {
    const el=scroll.value?.querySelector('.outline-row.active')
    if(el && (el.offsetTop<scroll.value.scrollTop || el.offsetTop+el.clientHeight>scroll.value.scrollTop+scroll.value.clientHeight))el.scrollIntoView({block:'nearest'})
  }
},{flush:'post'})
function search(){gotoTab('files');nextTick(()=>input.value?.focus())}
function showOutline(){gotoTab('outline')}
function locate(){
  gotoTab('files')
  query.value=''
  let path=dir(p.current)
  while(path){expanded.value.add(path);path=dir(path)}
  nextTick(()=>scroll.value?.querySelector('.tree-row.selected')?.scrollIntoView({block:'nearest'}))
}
defineExpose({search,showOutline,locate,gotoTab})
</script>
<template>
  <aside class="sidebar" aria-label="侧边栏">
    <div class="brand"><button class="back-to-hub" title="返回我的仓库" aria-label="返回我的仓库" @click="emit('home')"><img src="/logo.svg" width="30" height="30" alt=""><strong>云笺 Workspace</strong></button>
      <button class="icon collapse" title="收起侧边栏" aria-label="收起侧边栏" @click="emit('toggle')"><PanelLeftClose/></button>
    </div>
    <button class="project-picker" @click="emit('switcher')" :title="project.fullName" aria-label="切换仓库">
      <FolderGit2 :size="19"/><span class="one-line">{{project.name}}</span><ChevronsUpDown :size="15"/>
    </button>
    <div class="s-tabs" role="group" aria-label="侧边栏内容">
      <button @click="gotoTab('files')" :class="{chosen:tab==='files'}"><Files/>文件</button>
      <button @click="gotoTab('outline')" :class="{chosen:tab==='outline'}"><ListTree/>大纲</button>
    </div>
    <div v-show="tab==='files'" class="s-search"><Search :size="17"/><input ref="input" placeholder="搜索文件" v-model="query" aria-label="搜索文件" @keydown.esc="query=''" @keydown.enter="query && result.length && choose(result[0])">
      <button class="icon small" v-if="query" @click="query='';input.focus()" aria-label="清空搜索"><X/></button>
      <kbd v-else>⌘ K</kbd>
    </div>
    <div class="s-scroll" :key="tab" ref="scroll">
      <template v-if="tab==='files'">
        <template v-if="!query.trim() && pins.length">
          <div class="side-label">快捷访问 <Pin :size="13"/></div>
          <button v-for="item in pins" :key="item.path" class="quick" :title="item.path" :class="{selected:item.path===current}" @click="choose(item)">
            <FileIcon :file="item"/><span class="one-line">{{item.title}}</span>
            <span v-if="item.badge.length<=5" class="format-tag" :class="item.kind">{{item.badge}}</span><span v-if="item.path===current && dirty" class="dot-mark"></span>
          </button>
          <div class="side-rule"></div>
        </template>
        <div class="side-label group" v-if="!query.trim()"><span>项目文件</span>
          <button class="icon small" title="刷新文件列表" aria-label="刷新文件列表" @click="emit('refresh')" :disabled="refreshBusy"><RotateCw :class="{spin:refreshBusy}"/></button>
          <button class="icon small" title="新建文件" aria-label="新建文件" @click="emit('create')"><FilePlus2/></button>
        </div>
        <div v-else class="side-label">找到 {{result.length}} 个文件</div>
        <button v-for="item in result" :key="item.path" :style="{'--depth':item.level}" :class="['tree-row',{selected:item.path===current,searching:!!query.trim()}]"
          @click="choose(item)" :title="item.path" :aria-label="item.name" :aria-expanded="item.folder?expanded.has(item.path):undefined">
          <template v-if="item.folder">
            <ChevronRight class="chev" :class="{down:expanded.has(item.path)}" :size="14"/>
            <component :is="expanded.has(item.path)?FolderOpen:Folder" :size="18" class="folder-icon"/>
          </template>
          <FileIcon v-else :file="item" class="tree-file" :size="17"/>
          <span class="label-text"><span class="one-line">{{item.short || item.name}}</span><small v-if="query.trim()">{{dir(item.path)||'根目录'}}</small></span>
          <span v-if="item.release" class="release">{{item.release}}</span>
        </button>
        <div v-if="query.trim()&&!result.length" class="side-empty"><FileSearch/>换个关键词试试</div>
      </template>
      <template v-else>
        <div class="side-label outline-label">{{ isPdf?'PDF 目录':'文稿大纲' }}</div>
        <button v-for="(item,i) in outline" :key="i" class="outline-row" :class="{active:i===active,first:item.level<=(isPdf?1:2)}"
          :style="{'--indent':Math.max(0,item.level-(isPdf?1:2))}" @click="emit('jump',item)">
          <span>{{item.title}}</span><small v-if="isPdf">{{item.page}}</small>
        </button>
        <div v-if="!outline.length" class="side-empty"><List/>当前文件没有可用大纲</div>
      </template>
    </div>
    <footer class="sidebar-foot">
      <button class="branch" v-if="branch" :title="branch+' · Git 同步'" aria-label="打开分支同步" @click="emit('sync')"><GitBranch :size="16"/><span class="one-line">{{branch}}</span></button>
      <span class="connection" :class="{offline:!online}"><i></i>{{online?'本机可用':'读取失败'}}</span>
      <button class="icon side-theme" :title="dark?'浅色模式':'深色模式'" :aria-label="dark?'浅色模式':'深色模式'" @click="emit('theme')"><Sun v-if="dark"/><Moon v-else/></button>
      <button class="icon help" title="工作台说明" aria-label="工作台说明" @click="emit('help')"><CircleHelp/></button>
    </footer>
  </aside>
</template>
