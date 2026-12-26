<script setup>
import {computed, watch, ref, shallowRef, onBeforeUnmount, onMounted, nextTick, defineAsyncComponent} from 'vue'
import {Waves,Check, ChevronRight, CircleHelp, Tablet, CloudDownload, Download, PackageOpen, ArrowUpCircle, ExternalLink, FileText, Github, Layers3, LoaderCircle, LockKeyhole, Plus, RefreshCw, Search, X, CircleAlert, Trash2, CircleStop} from 'lucide-vue-next'
import {api, get, message, scope, store, size, clearProject, draftCount} from './api'
import {turnBook} from './bookMotion'
import {motion,reveal} from './motion'
const App = defineAsyncComponent(()=>import('./App.vue'))
import Bookshelf from './Bookshelf.vue'
import BookCover from './BookCover.vue'
import {createBooks,scenes,skins} from './books'
import Scenery from './Scenery.vue'
import ProjectSource from './ProjectSource.vue'
import AccountCard from './AccountCard.vue'
import BayHeading from './BayHeading.vue'
import './connections.css'
import RepoIcon from './RepoIcon.vue'
const entries=shallowRef([]), loaded=ref(false), refreshing=ref(false), failure=ref(''), query=ref('')
const dialog=ref(), modal=ref(''), focusBox=ref(), url=ref(''), error=ref(''), canClone=ref(false)
const working=ref(false), cloneJob=ref(null), checked=ref(null), current=shallowRef(null), workspace=ref()
const search=ref(), notice=ref(''), filter=ref('all'), dark=ref(get('appearance','light')==='dark')
let running=true, noteTimeout, pollId, pollEpoch=0, requestId=0, checkSeq=0
const removing=ref(null), review=ref(null), discard=ref(false), checking=ref(false), cancelling=ref(false)
const risky=computed(()=>review.value && (review.value.risk||review.value.drafts!==0))
const local=computed(()=>entries.value.filter(r=>r.local))
const owner=ref(''), version=ref(''), update=ref(null), localName=ref(''), creating=ref(false)
const accountFrom=ref(''), signingOut=ref(false), authNote=ref(''), lastCatalog=ref(0)
const returnLabel=computed(()=>({add:'继续添加仓库',search:'返回仓库列表',settings:'返回设置'})[accountFrom.value])
const remoteCount=computed(()=>entries.value.filter(item=>!item.local).length)
const localClones=computed(()=>local.value.filter(item=>!item.offline).length)
const releases='https://github.com/YHyy-ops/yunjian-workspace/releases/latest'
const progress=computed(()=>cloneJob.value?.total>0?Math.min(100,Math.round(cloneJob.value.completed/cloneJob.value.total*100)):0)
const results=computed(()=>entries.value.filter(r=>{
  if((filter.value==='ready'&&!r.local)||(filter.value==='remote'&&r.local))return false
  return query.value.trim().toLowerCase().split(/\s+/).every(part=>r.fullName.toLowerCase().includes(part))
}))
const books=computed(()=>createBooks(local.value))
const byId=computed(()=>new Map(books.value.map(b=>[b.repo.id,b])))
const currentBook=computed(()=>byId.value.get(current.value?.id))
const scene=ref(Object.keys(scenes).includes(get('scene'))?get('scene'):'sky'), progressScene=ref(0)
const view=ref('home'), start=ref({mode:'resume'}), dressing=ref()
const searchRepo=ref(), fileList=shallowRef([]), searchError=ref(''), resultLimit=ref(60)
const matches=computed(()=>{
  const q=query.value.trim().toLowerCase()
  return q && filter.value!=='remote'?fileList.value.filter(f=>f.path.toLowerCase().includes(q)):[]
})
function setScene(key){
  scene.value=key
  if(!store('scene',key))banner('无法保存背景设置')
}
function dress(b){dressing.value=b;show('cover')}
function useSkin(index) {
  if(dressing.value.set('cover',index))close()
  else error.value='无法保存封面，请检查本机存储空间'
}
function discover(repo,mode='all') {
  filter.value=mode
  searchRepo.value=repo?.id||get('recent-project')||local.value[0]?.id
  query.value=''
  resultLimit.value=60
  show('search')
  nextTick(()=>search.value?.focus())
}
watch([modal,searchRepo],async([which,id],_,cleanup)=>{
  fileList.value=[]
  searchError.value=''
  if(which!=='search'||!id)return
  let active=true
  cleanup(()=>{active=false})
  try {
    const {files}=await api('list',{repo:id})
    if(active)fileList.value=files
  }catch(e){if(active)searchError.value=message(e)}
})
function launch(repo,mode,path){
  close()
  visit(repo,'push',{mode,path})
}
function findResult(path){
  const repo=local.value.find(r=>r.id===searchRepo.value)
  if(repo)launch(repo,'file',path)
}
function firstResult(){
  if(results.value.length===1&&!matches.value.length)choose(results.value[0])
  else if(matches.value.length)findResult(matches.value[0].path)
}
const jobActive=computed(()=>!!cloneJob.value)
function isEmpty(repo){return !repo.local && (repo.empty || (!repo.branch && repo.size===0))}
function applyTheme(){
  const night=view.value==='writer' && dark.value
  window.Yunjian.appearance(night)
  document.documentElement.dataset.theme=night?'dark':'light'
  document.querySelector('meta[name=theme-color]')?.setAttribute('content',night?'#111521':'#f6f8fc')
}
function theme(){
  dark.value=!dark.value
  store('appearance',dark.value?'dark':'light')
  applyTheme()
}
applyTheme()
watch(view,applyTheme)
watch(motion,enabled=>{
  store('motion',enabled)
  window.Yunjian.motion?.(enabled)
})
function banner(text){
  notice.value=text
  clearTimeout(noteTimeout)
  noteTimeout=setTimeout(()=>notice.value='',2700)
}
async function refresh(show=false){
  const seq=++requestId
  refreshing.value=true
  try{
    const data=await api('repositories',{refresh:show})
    if(!running||seq!==requestId)return
    owner.value=data.login
    lastCatalog.value=data.catalogTime||0
    version.value=data.version
    canClone.value=data.canClone
    failure.value=''
    for(const receipt of data.removed||[]){
      if(clearProject(receipt.id)&&receipt.clean){
        try {await api('clearReceipt',{},{receipt:receipt.receipt})}
        catch {failure.value='清理记录未能移除，下次打开会重试。'}
      }else failure.value='仓库已移除，部分临时文件或草稿未清理。请重新打开云笺重试。'
    }
    if(!running||seq!==requestId)return
    entries.value=data.repositories
    if(data.download&&!cloneJob.value){
      checked.value=entries.value.find(e=>e.fullName===data.download.fullName)||data.download
      readJob(data.download)
    }
    if(show&&modal.value!=='account')banner(data.login?'已刷新 GitHub 仓库清单':'已刷新本地仓库')
    return true
  }catch(e){
    if(seq===requestId)failure.value=message(e)
    return false
  }finally{
    if(seq===requestId){refreshing.value=false;loaded.value=true}
  }
}
const host=ref(), returning=ref(false)
let turn,homeAction
function settleBook(){
  turn=null
  if(homeAction){
    const action=homeAction
    homeAction=null
    returning.value=false
    action()
  }
}
watch(workspace,app=>{
  if(!app || !current.value)return
  if(start.value.mode==='directory')turn=turnBook(host.value,current.value.id,true,settleBook)
  if(!turn)reveal(host.value.querySelector('.workspace'),0,6)
},{flush:'post'})
watch(view,next=>{if(next!=='directory' && !returning.value)turn?.stop()})
function returnToShelf(action){
  homeAction=action
  returning.value=true
  if(turn){turn.reverse();return}
  turn=turnBook(host.value,current.value.id,false,settleBook)
  if(!turn){settleBook();nextTick(()=>reveal(host.value?.querySelector('.jb-library'),0,5))}
}
function mountRepo(repo,change='push',intent={mode:'resume'}){
  start.value=intent
  view.value=repo?(intent.mode==='directory'?'directory':'writer'):'home'
  current.value=repo
  if(repo){
    store('recent-project',repo.id)
    scope(repo).store('visited',Date.now())
    document.title=repo.name+' · 云笺 Workspace'
  }else{
    document.title='云笺 Workspace'
    query.value=''
    filter.value='all'
    refresh()
  }
  if(change!=='pop'){
    const addr=location.pathname+location.search+(repo?'#repo='+repo.id:'')
    history[change+'State']({},'',addr)
  }
}
function visit(repo,change='push',intent){
  if(returning.value||repo?.id===current.value?.id)return
  const go=()=>{
    if(!repo&&view.value==='directory'&&workspace.value)returnToShelf(()=>mountRepo(null,change))
    else {turn?.stop();mountRepo(repo,change,intent)}
  }
  if(current.value && workspace.value?.leave)workspace.value.leave(go)
  else go()
}
function fromLink(){
  const id=location.hash.match(/^#repo=([a-f0-9]{24})$/)?.[1]
  const repo=local.value.find(r=>r.id===id)
  if(id&&!repo)banner('该仓库当前不在工作区')
  if(current.value&&workspace.value){
    if(current.value.id===repo?.id)return
    // Restore the current URL until saving or stashing a draft succeeds.
    history.replaceState({},'',location.pathname+location.search+'#repo='+current.value.id)
    visit(repo||null,'replace')
  }else if(repo)mountRepo(repo,'pop')
}
function pop(){
  if(dialog.value?.open)close()
  fromLink()
}
function show(which){
  if(which==='account'){
    accountFrom.value=modal.value
    signingOut.value=false
    authNote.value=''
  }
  error.value=''
  modal.value=which
  if(which==='update')checkUpdate()
  nextTick(()=>{
    if(!dialog.value?.open)dialog.value?.showModal()
    if(which==='add' && !checked.value)focusBox.value?.focus()
  })
}
watch(modal,(next,prev)=>{
  if(!next || !prev || !dialog.value?.open)return
  dialog.value.scrollTop=0
  const back=prev==='account'||(prev==='search'&&next==='settings')
  reveal(dialog.value.querySelector('.dialog-inner'),back?-9:9,0,180)
},{flush:'post'})
function dismiss(){
  if(working.value)return
  if(modal.value==='account'){
    if(signingOut.value){signingOut.value=false;error.value='';return}
    if(accountFrom.value){show(accountFrom.value);return}
  }
  close()
}
function close(){
  if(working.value)return
  checkSeq++
  checking.value=false
  modal.value=''
  dialog.value?.close()
}
function choose(r){
  if(r.local){launch(r,'directory');return}
  add(r)
}
function add(repo=null){
  if(jobActive.value){show('progress');return}
  creating.value=false
  localName.value=''
  url.value=repo?.fullName||''
  checked.value=repo?{...repo}:null
  show('add')
}
function opened(r){
  if(current.value?.id===r.id){close();return}
  close()
  visit(r)
}
async function inspect(){
  if(working.value||!url.value.trim())return
  // Pasted credentials do not belong in repository URLs or validation errors.
  if(/github_pat_|ghp_|^https?:\/\/[^/]+@/i.test(url.value)){
    url.value=''
    error.value='仓库地址不能包含凭据，请通过「连接 GitHub」输入令牌。'
    return
  }
  error.value=''
  working.value=true
  try{
    const s=url.value.trim().replace(/^https:\/\/github\.com\//i,'').replace(/\/+$/,'').replace(/\.git$/i,'')
    const existing=entries.value.find(r=>!r.offline && r.fullName.toLowerCase()===s.toLowerCase())
    if(existing){checked.value={...existing};return}
    if(!/^[\w-]+\/[A-Za-z0-9._-]+$/.test(s))throw Error('请输入 GitHub 仓库地址或 所有者/仓库名。')
    const result=await api('inspect',{}, {fullName:s})
    checked.value={...result,name:result.fullName.split('/')[1],owner:result.fullName.split('/')[0]}
  }catch(e){error.value=message(e)}
  finally{working.value=false}
}
function readJob(job){
  if(!running)return
  const seq=++pollEpoch
  clearTimeout(pollId)
  if(job.state==='pending'||job.state==='cancelling'){
    cloneJob.value=job
    cancelling.value=job.state==='cancelling'
    store('import',job)
    pollId=setTimeout(async()=>{
      try{
        const next=await api('import',{job:job.job})
        if(seq===pollEpoch)readJob(next)
      }catch(e){
        if(seq!==pollEpoch)return
        if(e.status===404){readJob({state:'failed',message:'任务已结束，请刷新仓库列表。'});refresh()}
        else readJob(job)
      }
    },cancelling.value?300:650)
    return
  }
  const auto=modal.value==='progress'&&!cancelling.value
  cancelling.value=false
  cloneJob.value=null
  store('import',null)
  if(job.state==='ready'){
    refresh().then(()=>{
      const repo=local.value.find(r=>r.id===job.id)
      if(!repo){if(modal.value==='progress')close();banner('已完成下载，请刷新仓库列表');return}
      if(auto && modal.value==='progress'){close();visit(repo)}
      else{if(modal.value==='progress')close();banner('已添加 '+repo.name)}
    })
  }else if(job.state==='cancelled'){
    if(modal.value==='progress')close()
    if(checked.value?.fullName===job.fullName&&modal.value!=='add')checked.value=null
    banner(job.message)
  }else if(modal.value==='progress'){
    modal.value='add'
    error.value=job.message
  }else banner(job.message)
}
async function cancelClone(){
  const job=cloneJob.value
  if(!job||cancelling.value)return
  const seq=++pollEpoch
  clearTimeout(pollId)
  error.value=''
  cancelling.value=true
  try{
    const result=await api('cancelImport',{job:job.job})
    if(seq===pollEpoch)readJob(result)
  }catch(e){
    if(seq!==pollEpoch)return
    if(modal.value==='progress')error.value=message(e)
    readJob(job)
  }
}
async function confirmRemoval(repo){
  if(working.value||!repo.local||current.value)return
  removing.value=repo
  review.value=null
  discard.value=false
  show('remove')
  working.value=true
  try{
    const info=await api('reviewRemoval',{repo:repo.id})
    review.value={...info,drafts:draftCount(repo.id)}
  }catch(e){error.value=message(e)}
  finally{working.value=false}
}
async function removeLocal(){
  const repo=removing.value, info=review.value
  if(!info||working.value||!repo?.local||(risky.value&&!discard.value))return
  working.value=true
  error.value=''
  try{
    const result=await api('removeLocal',{repo:repo.id},{
      token:info.token,fullName:repo.fullName,confirmed:true,discard:discard.value
    })
    const cleared=clearProject(repo.id)
    entries.value=entries.value.filter(p=>p.id!==repo.id)
    await refresh()
    working.value=false
    close()
    banner(cleared&&result.clean?'已从本机删除 '+repo.name:'已移除仓库，剩余清理将在下次打开时重试')
  }catch(e){error.value=message(e);review.value=null}
  finally{working.value=false}
}
async function clone(){
  const item=checked.value
  if(!item||working.value)return
  if(item.local){opened(item);return}
  error.value=''
  working.value=true
  try{
    const result=await api('import',{}, {fullName:item.fullName})
    working.value=false
    modal.value='progress'
    readJob(result)
  }catch(e){error.value=message(e)}
  finally{working.value=false}
}
async function newLocal(){
  if (!localName.value.trim()||working.value) return
  working.value=true
  error.value=''
  try {
    const project=await api('newLocal',{},{name:localName.value.trim()})
    await refresh()
    working.value=false
    opened(project)
  }catch(e){error.value=message(e)}
  finally{working.value=false}
}
async function refreshCatalog(){
  error.value=''
  if(!await refresh(true) && modal.value==='account')error.value=failure.value||'无法获取仓库列表，请重试。'
}
async function account(disconnect=false){
  if(working.value)return
  const replacing=!!owner.value
  error.value=''
  authNote.value=''
  working.value=true
  try {
    const reply=await api(disconnect?'disconnect':'account')
    if(reply.cancelled)return
    signingOut.value=false
    if(!await refresh()){
      error.value=failure.value||'账号已更新，请刷新仓库列表。'
      return
    }
    if(disconnect){
      if(filter.value==='remote')filter.value='all'
      authNote.value='已断开连接，本地仓库已保留'
    }else{
      authNote.value=replacing?'新令牌已验证并保存':'账号验证成功'
      working.value=false
      if(accountFrom.value==='add'&&url.value.trim()){
        show('add')
        banner('已连接 @'+owner.value+'，可以继续检查仓库')
      }
      void refreshCatalog()
    }
  }catch(e){error.value=message(e)}
  finally{working.value=false}
}
async function checkUpdate(){
  if(working.value||checking.value)return
  const seq=++checkSeq
  error.value=''
  update.value=null
  checking.value=true
  try {
    const result=await api('update')
    if(seq===checkSeq)update.value=result
  }catch(e){if(seq===checkSeq)error.value='暂时无法检查更新，可以在 GitHub 查看发布记录。'}
  finally{if(seq===checkSeq)checking.value=false}
}
async function updateNow(){
  if(working.value||!update.value?.newer||jobActive.value)return
  error.value=''
  working.value=true
  try{
    await api('updateNow',{}, {versionCode:update.value.versionCode})
    working.value=false
    close()
  }catch(e){error.value=message(e);update.value=null}
  finally{working.value=false}
}
function back(){
  if(returning.value)return true
  const opened=[...document.querySelectorAll('dialog[open]')].at(-1)
  if(opened){opened.dispatchEvent(new Event('cancel',{cancelable:true}));return true}
  if(current.value){
    if(!workspace.value?.back?.())visit(null,'replace')
    return true
  }
  return false
}
function shortcut(e){
  if(current.value||modal.value)return
  if((e.metaKey||e.ctrlKey)&&e.key.toLowerCase()==='k'){
    e.preventDefault()
    discover()
  }
}
onMounted(async()=>{
  window.yunjianBack=back
  window.addEventListener('popstate',pop)
  window.addEventListener('keydown',shortcut)
  await refresh()
  await nextTick()
  if (!running) return
  window.Yunjian.homeReady()
  if(!failure.value)fromLink()
  const pending=get('import')
  if(!cloneJob.value && pending?.job && ['pending','cancelling'].includes(pending.state)){
    checked.value=entries.value.find(e=>e.fullName===pending.fullName)||pending
    readJob(pending)
  }
})
onBeforeUnmount(()=>{
  homeAction=null;turn?.stop()
  running=false;clearTimeout(noteTimeout);clearTimeout(pollId)
  window.removeEventListener('popstate',pop)
  window.removeEventListener('keydown',shortcut)
})
</script>

<template>

  <div ref="host" class="yb" :class="{returning}" :data-view="view" :data-scene="scene">
    <Scenery :scene="scene" :progress="progressScene" :quiet="!!current"/>
    <Bookshelf :active-id="current?.id" :away="!!current" :class="{away:!!workspace}" :inert="current?'':undefined" :aria-hidden="current?true:undefined" :books="books" :loaded="loaded" :failure="failure" :downloading="jobActive"
      :scene="scene" @drift="progressScene=$event" @scene="setScene" @show="show" @notice="banner"
      @retry="refresh(true)" @add="add()" @search="discover" @cover="dress" @visit="launch"/>
    <div class="project-opening" v-if="current && !workspace"><LoaderCircle class="spin"/>正在打开 {{current.name}}</div>
    <App v-if="current" :key="current.id" ref="workspace" :project="current" :dark="dark"
      :book="currentBook" :start="start" @view="view=$event" @cover="dress" @home="visit(null)"
      @switcher="refresh();show('switcher')" @theme="theme"/>
  <dialog class="dialog hub-dialog" :data-page="modal" :class="{'hub-wide':['search','cover'].includes(modal)}" ref="dialog" @cancel.prevent="dismiss" @click.self="close">
    <div class="dialog-inner">
      <button class="icon close-dialog" aria-label="关闭" @click="close" :disabled="working"><X/></button>
      <template v-if="modal==='settings'">
        <BayHeading title="云笺" :kicker="'Workspace  ·  '+version"/>
        <div class="shelf-settings">
          <button @click="show('account')" aria-label="GitHub 仓库访问"><span class="account-initial" v-if="owner">{{owner[0].toUpperCase()}}</span><Github v-else/><span class="one-line">{{owner?'@'+owner:'连接 GitHub'}}</span><ChevronRight/></button>
          <button @click="discover()"><Layers3/>管理仓库<small>本机 {{local.length}} 个</small><ChevronRight/></button>
          <button role="switch" aria-label="界面动效" :aria-checked="motion" @click="motion=!motion"><Waves/>界面动效<small>{{motion?'跟随系统':'已关闭'}}</small><i class="switch-knob"></i></button>
          <button @click="show('update')" aria-label="版本与更新"><ArrowUpCircle/>检查更新<ChevronRight/></button>
          <button @click="show('help')"><CircleHelp/>使用说明<ChevronRight/></button>
        </div>
      </template>
      <template v-if="modal==='cover'">
        <h2>更换封面</h2>
        <p class="one-line">{{dressing.repo.fullName}} · 仅保存在本机</p>
        <div class="skin-list">
          <button v-for="(skin,i) in skins" :key="i" :aria-pressed="dressing.cover===i" @click="useSkin(i)">
            <span><BookCover :book="{...dressing,cover:i}"/></span>
            <b><Check v-if="dressing.cover===i" :size="14"/>{{skin.name}}</b>
          </button>
        </div>
        <div v-if="error" role="alert">{{error}}</div>
      </template>
      <template v-if="modal==='search'">
        <BayHeading :icon="Layers3" :title="filter==='remote'?'可添加的仓库':'仓库与文件'" :kicker="filter==='remote'&&owner?'@'+owner:'本机 '+local.length+' 本'"/>
        <div class="shelf-search">
          <Search :size="18"/>
          <input v-model="query" ref="search" placeholder="搜索仓库或文件" aria-label="搜索仓库" @keydown.enter.prevent="firstResult">
          <button v-if="query" class="icon small" aria-label="清空搜索" @click="query=''"><X/></button>
          <button class="icon" @click="refresh(true)" aria-label="刷新仓库列表" :disabled="refreshing"><RefreshCw :class="{spin:refreshing}"/></button>
        </div>
        <div class="shelf-filters">
          <select aria-label="按状态筛选" v-model="filter">
            <option value="all">全部仓库</option><option value="ready">已在本机</option><option value="remote">仅 GitHub</option>
          </select>
          <select v-if="local.length&&filter!=='remote'" v-model="searchRepo" aria-label="查找文件的仓库">
            <option v-for="repo of local" :value="repo.id" :key="repo.id">文件 · {{repo.name}}</option>
          </select>
        </div>
        <p v-if="failure||searchError" class="repo-warning">{{failure||searchError}}</p>
        <div class="shelf-results">
          <button v-for="f in matches.slice(0,resultLimit)" :key="f.path" class="search-file" @click="findResult(f.path)">
            <FileText/><span class="one-line">{{f.path}}</span><ChevronRight/>
          </button>
          <div v-for="repo in results.slice(0,resultLimit)" :key="repo.id||repo.fullName" class="search-item">
            <button :aria-label="(repo.local?'打开 ':'添加 ')+repo.fullName" @click="choose(repo)">
              <RepoIcon :book="byId.get(repo.id)" :index="entries.indexOf(repo)"/>
              <span class="one-line">{{repo.fullName}}<small>{{repo.local?'已在本机':isEmpty(repo)?'空仓库':'仅 GitHub'}} · {{repo.branch||'无分支'}}</small></span>
              <LockKeyhole v-if="repo.visibility==='private'" :size="16"/>
              <CloudDownload v-if="!repo.local"/><ChevronRight v-else/>
            </button>
            <button v-if="repo.local&&!current" class="remove-action" :aria-label="'从本机删除 '+repo.fullName" @click="confirmRemoval(repo)"><Trash2 :size="17"/></button>
          </div>
          <button v-if="Math.max(results.length,matches.length)>resultLimit" class="secondary" @click="resultLimit+=60">显示更多</button>
          <p v-if="!results.length&&!matches.length" class="search-empty">
            {{refreshing?'正在获取仓库列表…':query.trim()?'没有匹配项，试试其他关键词。':filter==='remote'?(owner?'没有可添加的仓库。可刷新列表，或检查令牌的仓库访问范围。':'连接 GitHub 后即可浏览授权仓库。'):'这里还没有仓库。'}}
          </p>
        </div>
        <div class="dialog-actions">
          <button class="secondary" @click="show('account')"><Github/>{{owner||'连接 GitHub'}}</button>
          <button class="primary" @click="add()"><Plus/>{{jobActive?'查看进度':'添加仓库'}}</button>
        </div>
      </template>
      <template v-if="modal==='switcher'">
        <BayHeading title="切换仓库" :kicker="'本机 '+local.length+' 本'" :icon="Layers3"/>
        <div class="repo-options" role="group" aria-label="切换仓库">
          <button v-for="(r,i) in entries" :key="r.id||r.fullName" :aria-label="r.local?r.fullName:'克隆 '+r.fullName" @click="r.local?opened(r):add(r)" :class="{selected:r.id===current?.id}">
            <RepoIcon :book="byId.get(r.id)" :index="i"/><span class="one-line">{{r.name}}<small>{{r.owner||'本地仓库'}}{{r.branch?' · '+r.branch:''}}</small></span>
            <span v-if="!r.local" class="quick-clone"><CloudDownload :size="16"/>克隆</span>
            <Check v-else-if="current?.id===r.id"/><ChevronRight v-else/>
          </button>
        </div>
        <div class="switcher-actions">
          <button class="secondary" @click="close();visit(null)"><Layers3/>我的仓库</button>
          <button class="primary" v-if="canClone" @click="add()"><Plus/>{{jobActive?'查看进度':'添加仓库'}}</button>
        </div>
      </template>
      <ProjectSource v-if="modal==='add'" ref="focusBox" v-model:url="url" v-model:name="localName" v-model:creating="creating"
        :owner="owner" :checked="checked" :empty="!!checked&&isEmpty(checked)" :busy="working" :error="error"
        @connect="show('account')" @browse="discover(null,'remote')" @reset="checked=null;error='';url=''"
        @submit="creating?newLocal():checked?clone():inspect()" @clear="error=''" @cancel="close"/>
      <template v-if="modal==='progress'">
        <BayHeading :icon="CloudDownload" kicker="GitHub" :title="cancelling?'正在取消下载':'正在克隆仓库'" aria-live="polite"/>
        <p class="repo-path">{{cloneJob?.fullName || checked?.fullName}}</p>
        <div class="clone-meter" role="status"><strong>{{cancelling?'正在停止下载并清理临时文件':cloneJob?.stage||'连接 GitHub'}}</strong><span v-if="!cancelling&&cloneJob?.total>0">{{progress}}%</span></div>
        <progress v-if="!cancelling&&cloneJob?.total>0" :value="progress" max="100" aria-label="克隆进度"></progress>
        <progress v-else aria-label="正在处理"></progress>
        <p>{{cancelling?'清理完成后会通知你，其他仓库不受影响。':'收起后仍会继续下载。取消下载会清理这次克隆产生的临时文件。'}}</p>
        <div class="repo-warning" v-if="error" role="alert">{{error}}</div>
        <div class="dialog-actions">
          <button class="secondary cancel-transfer" @click="cancelClone" :disabled="cancelling||!cloneJob"><CircleStop/>{{cancelling?'正在清理':'取消下载'}}</button>
          <button class="primary" @click="close">收起窗口</button>
        </div>
      </template>
      <template v-if="modal==='remove'">
        <div class="modal-symbol remove-symbol"><Trash2/></div>
        <h2>从本机删除仓库？</h2>
        <div class="confirm-repo"><Tablet v-if="removing.offline"/><Github v-else/><strong>{{removing.fullName}}</strong><span v-if="review?.bytes>=0" class="removal-size">{{size(review.bytes)}}</span></div>
        <p v-if="!review&&working">正在检查本机文件和提交…</p>
        <template v-if="review">
          <p v-if="review.offline">这是纯本地仓库。删除后无法从 GitHub 恢复。</p>
          <p v-else>只删除这台设备上的副本。GitHub 上的仓库不受影响，之后可以重新克隆。</p>
          <p>本机文件、Git 历史、保存记录和草稿会一并清除。此操作无法撤销。</p>
          <div v-if="risky" class="repo-warning removal-risk" role="alert">
            <div v-if="review.unknown">无法确认 Git 同步状态，请先备份重要文件。</div>
            <div v-if="review.changes">有 {{review.changes}} 个文件尚未提交。</div>
            <div v-if="review.ahead">比上次同步记录多 {{review.ahead}} 个本地提交，请确认已推送。</div>
            <div v-if="review.ignored">此仓库还有被 Git 忽略的文件。</div>
            <div v-if="review.drafts>0">有 {{review.drafts}} 份未保存的草稿。</div>
            <div v-if="review.drafts<0">无法读取草稿状态，请先确认已备份。</div>
            <label class="discard-confirm"><input type="checkbox" v-model="discard" :disabled="working">我确认清除本机内容，包括未同步的改动</label>
          </div>
        </template>
        <div v-if="error" class="repo-warning" role="alert">{{error}}</div>
        <div class="dialog-actions">
          <button class="secondary" @click="close" :disabled="working">取消</button>
          <button class="primary warning" @click="removeLocal" :disabled="working||!review||(risky&&!discard)"><LoaderCircle v-if="working" class="spin"/><Trash2 v-else/>{{working&&review?'正在删除':'从本机删除'}}</button>
        </div>
      </template>
      <template v-if="modal==='help'">
        <BayHeading title="使用云笺" kicker="Workspace  ·  使用说明"/>
        <div class="help-body">
          <h3>选择仓库</h3>
          <p>滑动书架或轻点书脊选书，再点封面翻开目录。「继续阅读」或「继续编辑」回到上次的文件。点右上角加号可从 GitHub 克隆或新建本地仓库。</p>
          <h3>阅读和书签</h3>
          <p>点侧栏的「大纲」跳转章节。手动浏览大纲会暂停跟随，点定位图标恢复。点文件右侧的书签标记常用文稿，再点「项目文件」旁的书签筛选。</p>
          <h3>账号和动效</h3>
          <p>点「云笺」里的 GitHub 账号可更换令牌或断开连接。想直接切换页面，可关闭「界面动效」。</p>
          <h3>停止下载或清除副本</h3>
          <p>点「查看进度」可取消下载并清理临时文件。要移除已下载的仓库，点左上角「云笺 → 管理仓库」，再点对应仓库右侧的删除图标。请先推送或备份要保留的内容。</p>
          <h3>在仓库间切换</h3>
          <p>打开文件后，点顶部的封面或文件名切换仓库。点左上角的返回箭头可以回到目录，再点一次回到书架。切换前可以保存修改或将草稿暂存在本机。</p>
          <h3>保存与同步</h3>
          <p>打开仓库后点「Git 同步」拉取更新。编辑后先保存，在同步面板勾选文件并提交。点「推送到 GitHub」核对目标分支和提交记录，确认后才会更新远端。</p>
        </div>
      </template>
      <AccountCard v-if="modal==='account'" :owner="owner" :remote="remoteCount" :local-clones="localClones"
        :refreshed="lastCatalog" :loading="refreshing" :error="error" :busy="working" :confirm="signingOut"
        :feedback="authNote" :return-label="returnLabel"
        @connect="account()" @disconnect="account(true)" @confirm="signingOut=$event;error=''"
        @refresh="refreshCatalog" @browse="discover(null,'remote')" @return="dismiss"/>
      <template v-if="modal==='update'">
        <BayHeading :icon="PackageOpen" title="云笺 Workspace" :kicker="'Android 平板版 · 当前版本 '+version"/>
        <div class="help-body">
          <h3>{{checking?'正在检查更新…':update?(update.newer?'发现新版本 '+update.versionName:'已是最新版本'):'版本与更新'}}</h3>
          <p v-if="update?.newer">安装包 {{size(update.bytes)}}。云笺会下载、校验并交给安卓更新，保留本机仓库。若系统要求，请允许云笺安装应用或点「更新」。</p>
          <p v-else-if="!checking">新版本由云笺的 GitHub 仓库提供。检查更新时不会使用你的 GitHub 令牌。</p>
          <p v-if="update?.newer && jobActive" class="repo-warning">请先等待仓库下载完成，或取消下载后再更新。</p>
          <details v-if="update?.newer" class="checksum"><summary>查看 SHA-256 校验值</summary><code>{{update.sha256}}</code></details>
          <a class="inline-link" :href="releases" target="_blank" rel="noopener noreferrer">GitHub 发布记录 <ExternalLink :size="14"/></a>
          <a class="inline-link" href="https://github.com/YHyy-ops/yunjian-workspace/blob/main/THIRD_PARTY_LICENSES.txt" target="_blank" rel="noopener noreferrer" style="margin-left:20px">第三方许可 <ExternalLink :size="14"/></a>
        </div>
        <div class="dialog-actions">
          <button class="secondary" @click="close" :disabled="working">关闭</button>
          <button v-if="update?.newer" class="primary" @click="updateNow" :disabled="working||jobActive"><Download/>立即更新</button>
          <button v-else class="primary" @click="checkUpdate" :disabled="working||checking"><RefreshCw :class="{spin:checking}"/>{{checking?'正在检查':'检查更新'}}</button>
        </div>
      </template>
      <div v-if="error && modal==='update'" class="repo-warning" role="alert"><CircleAlert :size="17"/>{{error}}</div>
    </div>
  </dialog>
  <Transition name="fade"><div class="toast" v-if="notice&&!modal" role="status"><Check/>{{notice}}</div></Transition>
  </div>
</template>
