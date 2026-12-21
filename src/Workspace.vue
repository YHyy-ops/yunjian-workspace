<script setup>
import {computed,ref,shallowRef,onBeforeUnmount,onMounted,nextTick,defineAsyncComponent} from 'vue'
import {ArrowRight, Check, ChevronDown, ChevronRight, CircleHelp, Clock3, Tablet, CloudDownload, Download, PackageOpen, FolderPlus, LogOut, ArrowUpCircle, ExternalLink, FileText, FolderGit2, GitBranch, Github, Globe2, Layers3, LoaderCircle, LockKeyhole, Moon, Plus, RefreshCw, Search, Sun, X, CircleAlert, ArrowUpRight, Trash2, CircleStop} from 'lucide-vue-next'
import {api,base,get,message,scope,store,size,clearProject,draftCount} from './api'
const App = defineAsyncComponent(()=>import('./App.vue'))
import Scenery from './Scenery.vue'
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
const releases='https://github.com/YHyy-ops/yunjian-workspace/releases/latest'
const progress=computed(()=>cloneJob.value?.total>0?Math.min(100,Math.round(cloneJob.value.completed/cloneJob.value.total*100)):0)
const results=computed(()=>entries.value.filter(r=>{
  if((filter.value==='ready'&&!r.local)||(filter.value==='remote'&&r.local))return false
  return query.value.trim().toLowerCase().split(/\s+/).every(part=>r.fullName.toLowerCase().includes(part))
}))
const recent=computed(()=> local.value.find(r=>r.id===get('recent-project')) || local.value[0])
const lastFile=computed(()=>{
  if(!recent.value)return ''
  const last=scope(recent.value).get('last',recent.value.pins?.[0]||'')
  return last?base(last):''
})
const jobActive=computed(()=>!!cloneJob.value)
function isEmpty(repo){return !repo.local && (repo.empty || (!repo.branch && repo.size===0))}
function applyTheme(){
  window.Yunjian.appearance(dark.value)
  document.documentElement.dataset.theme=dark.value?'dark':'light'
  document.querySelector('meta[name=theme-color]')?.setAttribute('content',dark.value?'#111521':'#f6f8fc')
}
function theme(){
  dark.value=!dark.value
  store('appearance',dark.value?'dark':'light')
  applyTheme()
}
applyTheme()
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
    if(show)banner(data.login?'已刷新 GitHub 仓库清单':'已刷新本地仓库')
    return true
  }catch(e){
    if(seq===requestId)failure.value=message(e)
    return false
  }finally{
    if(seq===requestId){refreshing.value=false;loaded.value=true}
  }
}
function mountRepo(repo,change='push'){
  current.value=repo
  if(repo){
    store('recent-project',repo.id)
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
function visit(repo,change='push'){
  if(repo?.id===current.value?.id)return
  const go=()=>mountRepo(repo,change)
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
  error.value=''
  modal.value=which
  if(which==='update')checkUpdate()
  nextTick(()=>{
    if(!dialog.value.open)dialog.value.showModal()
    if(which==='add' && !checked.value)focusBox.value?.focus()
  })
}
function close(){
  if(working.value)return
  checkSeq++
  checking.value=false
  modal.value=''
  dialog.value?.close()
}
function choose(r){
  if(r.local){visit(r);return}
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
async function account(disconnect=false){
  if (working.value) return
  error.value=''
  working.value=true
  try {
    const response=await api(disconnect?'disconnect':'account')
    if(response.cancelled)return
    await refresh()
    working.value=false
    close()
    if(disconnect)banner('已断开 GitHub，保留本地仓库')
    else await refresh(true)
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
  const opened=[...document.querySelectorAll('dialog[open]')].at(-1)
  if(opened){opened.dispatchEvent(new Event('cancel',{cancelable:true}));return true}
  if(current.value){
    if(!workspace.value?.back?.())visit(null,'replace')
    return true
  }
  if(query.value){query.value='';return true}
  return false
}
function shortcut(e){
  if(current.value||modal.value)return
  if((e.metaKey||e.ctrlKey)&&e.key.toLowerCase()==='k'){
    e.preventDefault()
    search.value?.focus()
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
  running=false;clearTimeout(noteTimeout);clearTimeout(pollId)
  window.removeEventListener('popstate',pop)
  window.removeEventListener('keydown',shortcut)
})
</script>

<template>
  <div class="project-opening" v-if="current && !workspace"><LoaderCircle class="spin"/>正在打开 {{current.name}}</div>
  <App v-if="current" :key="current.id" ref="workspace" :project="current" :dark="dark" @home="visit(null)" @switcher="refresh();show('switcher')" @theme="theme"/>
  <div class="home" v-else>
    <div class="home-nav"><header class="bounds">
      <div class="wordmark"><img src="/logo.svg" width="35" height="35" alt=""><span>云笺 <b>Workspace</b></span></div>
      <nav class="home-tools">
        <button class="icon" @click="show('update')" title="版本与更新" aria-label="版本与更新"><ArrowUpCircle/></button>
        <button class="icon" @click="theme" :title="dark?'浅色模式':'深色模式'" :aria-label="dark?'浅色模式':'深色模式'"><Sun v-if="dark"/><Moon v-else/></button>
        <button class="icon" title="使用说明" aria-label="使用说明" @click="show('help')"><CircleHelp/></button>
        <span class="tool-divider"></span>
        <button class="profile-link" @click="show('account')" title="GitHub 仓库访问"><Github/><span>{{owner||'连接 GitHub'}}</span><ChevronDown :size="15"/></button>
      </nav>
    </header></div>
    <main class="bounds home-body">
      <section class="cover" v-if="loaded && (recent || !failure)">
        <Scenery/>
        <div class="cover-copy">
          <div class="cover-label"><Clock3 :size="16" v-if="recent"/><FolderGit2 v-else :size="16"/>{{recent?(get('recent-project')?'最近打开':'本地仓库'):'云笺 Workspace'}}</div>
          <h1 :title="recent?.fullName">{{recent?.name||'添加你的第一个仓库'}}</h1>
          <div v-if="recent" class="last-doc">
            <span v-if="recent.branch"><GitBranch/>{{recent.branch}}</span>
            <i v-if="recent.branch&&lastFile"></i>
            <span class="last-path" v-if="lastFile" :title="lastFile"><FileText/><b class="one-line">{{lastFile}}</b></span>
          </div>
          <button v-if="recent" class="resume" @click="visit(recent)">{{get('recent-project')?'继续工作':'打开笔记'}} <ArrowRight/></button>
          <button v-else-if="canClone" class="resume" @click="add()">添加仓库 <ArrowRight/></button>
        </div>
      </section>
      <div v-else-if="!loaded" class="cover skeleton"></div>
      <div class="section-heading">
        <div class="section-title"><h2>我的仓库</h2><span>{{entries.length}}</span></div>
        <div class="repo-tools">
          <div class="repo-search"><Search :size="17"/>
            <input v-model="query" placeholder="搜索仓库" ref="search" aria-label="搜索仓库" @keydown.esc="query=''" @keydown.enter="query && results.length===1 && choose(results[0])">
            <button v-if="query" class="icon small" aria-label="清空搜索" @click="query=''"><X/></button>
          </div>
          <button class="sync icon" @click="refresh(true)" title="刷新仓库列表" aria-label="刷新仓库列表" :disabled="refreshing"><RefreshCw :class="{spin:refreshing}"/></button>
          <button class="primary add-button" v-if="canClone" @click="add()">
            <LoaderCircle class="spin" v-if="jobActive"/><Plus v-else/>{{jobActive?'查看进度':'添加仓库'}}
          </button>
        </div>
      </div>
      <div v-if="failure" class="repo-warning"><CircleAlert :size="16"/>{{failure}}<button @click="refresh(true)">重试</button></div>
      <section class="repository-list" aria-label="仓库列表">
        <div class="repo-row list-head"><span>仓库名称</span><span>分支</span>
          <div class="state-filter"><select aria-label="按状态筛选" v-model="filter"><option value="all">全部状态</option><option value="ready">已在本机</option><option value="remote">仅 GitHub</option></select><ChevronDown :size="14"/></div>
          <span>操作</span>
        </div>
        <div class="repo-row repo-item" v-for="repo of results" :key="repo.id || repo.fullName">
          <button class="repo-main" :aria-label="(repo.local?'打开 ':'添加 ')+repo.fullName" @click="choose(repo)">
            <RepoIcon :project="repo" :index="entries.indexOf(repo)"/>
            <span class="repo-info">
              <span class="repo-name"><strong class="one-line">{{repo.name}}</strong>
                <span v-if="repo.visibility" :title="repo.visibility==='private'?'私有仓库':'公开仓库'" class="visibility">
                  <LockKeyhole v-if="repo.visibility==='private'"/><Globe2 v-else/>{{repo.visibility==='private'?'私有':'公开'}}
                </span>
              </span>
              <small class="one-line">{{repo.owner||'本地仓库'}}<span v-if="isEmpty(repo)" class="empty-note"> · 空仓库</span></small>
            </span>
          </button>
          <span class="repo-branch" :title="repo.branch"><GitBranch v-if="repo.branch"/><span class="one-line">{{isEmpty(repo)?'空仓库':(repo.branch||'—')}}</span></span>
          <span class="availability" :class="{ready:repo.local}"><i></i>{{repo.local?'已在本机':cloneJob?.fullName===repo.fullName?'正在克隆':'仅 GitHub'}}</span>
          <div class="row-actions">
            <span class="row-action" aria-hidden="true"><template v-if="repo.local">打开 <ArrowRight/></template><template v-else><CloudDownload/>{{cloneJob?.fullName===repo.fullName?'查看进度':'克隆'}}</template></span>
            <button v-if="repo.local" class="remove-action" :aria-label="'从本机删除 '+repo.fullName" title="从本机删除" @click="confirmRemoval(repo)">
              <Trash2 :size="16"/><span>删除</span>
            </button>
          </div>
        </div>
        <div class="no-projects" v-if="!results.length">
          <LoaderCircle v-if="!loaded" class="spin"/>
          <template v-else-if="query||filter!=='all'"><Search/>未找到匹配的仓库<button @click="query='';filter='all'">清除筛选</button></template>
          <template v-else><FolderGit2/>工作区中还没有仓库</template>
        </div>
      </section>
      <footer class="home-foot"><span><Tablet :size="16"/>{{local.length}} 个仓库可离线使用</span>
        <button @click="show('update')">云笺 {{version}} · 检查更新 <ArrowUpRight :size="14"/></button>
      </footer>
    </main>
  </div>
  <dialog class="dialog hub-dialog" ref="dialog" @cancel.prevent="close" @click.self="close">
    <div class="dialog-inner">
      <button class="icon close-dialog" aria-label="关闭" @click="close" :disabled="working"><X/></button>
      <template v-if="modal==='switcher'">
        <h2>切换仓库</h2>
        <div class="repo-options">
          <button v-for="(r,i) in entries" :key="r.id||r.fullName" :aria-label="r.local?r.fullName:'克隆 '+r.fullName" @click="r.local?opened(r):add(r)" :class="{selected:r.id===current?.id}">
            <RepoIcon :project="r" :index="i"/><span class="one-line">{{r.name}}<small>{{r.owner||'本地仓库'}}</small></span>
            <span v-if="!r.local" class="quick-clone"><CloudDownload :size="16"/>克隆</span>
            <Check v-else-if="current?.id===r.id"/><ChevronRight v-else/>
          </button>
        </div>
        <div class="switcher-actions">
          <button class="secondary" @click="close();visit(null)"><Layers3/>我的仓库</button>
          <button class="primary" v-if="canClone" @click="add()"><Plus/>{{jobActive?'查看进度':'添加仓库'}}</button>
        </div>
      </template>
      <form v-if="modal==='add'" @submit.prevent="creating?newLocal():checked?clone():inspect()">
        <div class="modal-symbol"><FolderPlus v-if="creating"/><FolderGit2 v-else/></div>
        <h2>{{checked?.local?'打开已有仓库':checked?'克隆仓库':'添加仓库'}}</h2>
        <div v-if="!checked" class="source-switch">
          <button type="button" :class="{active:!creating}" @click="creating=false;error=''"><Github/>从 GitHub 克隆</button>
          <button type="button" :class="{active:creating}" @click="creating=true;error=''"><Tablet/>本地新建</button>
        </div>
        <div v-if="creating">
          <label>仓库名称<input v-model="localName" :disabled="working" required placeholder="例如  读书笔记" autocomplete="off" maxlength="50"></label>
          <p>只保存在这台平板上，可以离线创建文件和 Git 提交。</p>
        </div>
        <div v-else-if="!checked">
          <label>GitHub 仓库地址<input v-model="url" :disabled="working" required ref="focusBox" placeholder="owner/repository 或 GitHub HTTPS 地址" autocomplete="off" autocapitalize="none" spellcheck="false"></label>
          <p>公开仓库可直接克隆。私有仓库需要先在首页右上角连接 GitHub。</p>
        </div>
        <template v-else>
          <div class="confirm-repo"><Github/><strong>{{checked.fullName}}</strong><span v-if="checked.branch"><GitBranch :size="14"/>{{checked.branch}}</span></div>
          <p v-if="isEmpty(checked)">这是一个空仓库。克隆后可以在工作台里新建第一个文件。</p>
          <p v-else>{{checked.local?'此仓库已有本地副本，可以继续上次的工作。':'将默认分支和提交历史下载到平板。GitHub 上的原仓库不会被修改。'}}</p>
        </template>
        <div class="repo-warning" v-if="error" role="alert">{{error}}</div>
        <div class="dialog-actions">
          <button v-if="checked" type="button" class="secondary" @click="checked=null;error='';url=''">换个地址</button>
          <button v-else type="button" class="secondary" @click="close" :disabled="working">取消</button>
          <button v-if="creating" class="primary" :disabled="working||!localName.trim()" type="submit">创建并打开 <ArrowRight/></button>
          <button v-else class="primary" :disabled="working||(!checked&&!url.trim())" type="submit"><LoaderCircle v-if="working" class="spin"/>{{checked?(checked.local?'直接打开':'克隆并打开'):'检查仓库'}}<ArrowRight v-if="!working"/></button>
        </div>
      </form>
      <template v-if="modal==='progress'">
        <div class="modal-symbol"><LoaderCircle class="spin"/></div>
        <h2 aria-live="polite">{{cancelling?'正在取消下载':'正在克隆仓库'}}</h2><p class="repo-path">{{cloneJob?.fullName || checked?.fullName}}</p>
        <div class="clone-meter"><strong>{{cancelling?'正在停止下载并清理临时文件':cloneJob?.stage||'连接 GitHub'}}</strong><span v-if="!cancelling&&cloneJob?.total>0">{{progress}}%</span></div>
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
        <h2>使用云笺 Workspace</h2>
        <div class="help-body">
          <h3>选择仓库</h3>
          <p>「继续工作」打开最近的文件。点「添加仓库」可输入 GitHub 链接。已经克隆的仓库可以直接打开。</p>
          <h3>停止下载或清除副本</h3>
          <p>点「查看进度」可取消下载并清理临时文件。要移除已下载的仓库，点首页对应行右侧的删除图标。请先推送或备份要保留的内容。</p>
          <h3>在仓库间切换</h3>
          <p>打开文件后，点侧边栏上方的仓库名切换，或点左上角返回首页。切换前可以保存修改或将草稿暂存在本机。</p>
          <h3>保存与同步</h3>
          <p>打开仓库后点「Git 同步」拉取更新。编辑后先保存，在同步面板勾选文件并提交。点「推送到 GitHub」核对目标分支和提交记录，确认后才会更新远端。</p>
        </div>
      </template>
      <template v-if="modal==='account'">
        <div class="modal-symbol"><Github/></div>
        <h2>{{owner?'已连接 '+owner:'连接 GitHub'}}</h2>
        <p v-if="owner">刷新首页可获取最新授权清单。提交使用你的 GitHub 用户名和隐私邮箱。断开后会清除本机令牌，已克隆的仓库仍保留在平板上。</p>
        <p v-else>连接后可以克隆私有仓库、查看授权清单和推送改动。浏览公开仓库无需连接。</p>
        <div class="help-body">
          <h3>如何连接</h3>
          <p>在 GitHub 创建细粒度个人访问令牌，仅选择需要的仓库。将 Contents 设为只读或读写，复制令牌，回到云笺粘贴到系统输入框。</p>
          <a class="inline-link" href="https://github.com/settings/personal-access-tokens/new?name=Yunjian%20Workspace&amp;contents=write&amp;metadata=read" target="_blank" rel="noopener noreferrer">在 GitHub 创建令牌 <ExternalLink :size="14"/></a>
          <p>令牌通过 Android Keystore 加密，仅供本机连接 GitHub。请勿将它发给他人。</p>
        </div>
        <div class="dialog-actions">
          <button v-if="owner" class="secondary" :disabled="working" @click="account(true)"><LogOut/>断开连接</button>
          <button class="primary" :disabled="working" @click="account(false)"><LoaderCircle v-if="working" class="spin"/><Github v-else/>{{owner?'更换令牌':'输入令牌'}}</button>
        </div>
      </template>
      <template v-if="modal==='update'">
        <div class="modal-symbol"><PackageOpen/></div>
        <h2>云笺 Workspace</h2>
        <p>Android 平板版 · 当前版本 {{version}}</p>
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
      <div v-if="error && (modal==='account'||modal==='update')" class="repo-warning" role="alert"><CircleAlert :size="17"/>{{error}}</div>
    </div>
  </dialog>
  <Transition name="fade"><div class="toast" v-if="notice&&!modal" role="status"><Check/>{{notice}}</div></Transition>
</template>
