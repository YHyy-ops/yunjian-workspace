<script setup>
import {reveal,tween} from './motion'
import {ref, shallowRef, computed, inject, nextTick, onMounted, onBeforeUnmount, watch} from 'vue'
import {ArrowLeft, GitBranch, GitCommitHorizontal, Github, GitMerge, ArrowDown, ArrowUp, ArrowRight, ChevronRight, RefreshCw, X, CircleCheck, CircleAlert, LoaderCircle, LockKeyhole, ExternalLink, History, UserRound, Globe2} from 'lucide-vue-next'
import {message} from './api'
import BookCover from './BookCover.vue'
import Segmented from './Segmented.vue'
import CommitHistory from './CommitHistory.vue'
import GitCompare from './GitCompare.vue'
import './sync.css'
import './review.css'

const props=defineProps({project:Object,book:Object,current:String,refreshFiles:Function,files:Array})
const emit=defineEmits(['close','state','open'])
const {api}=inject('workspace')
const shell=ref(),scroller=ref(),state=shallowRef(null),phase=ref(''),view=ref('home'),selected=ref([])
const note=ref(''),error=ref(''),success=ref(''),compare=shallowRef(null),file=ref(null)
const summary=shallowRef(null)
const tab=ref('changes'),previewError=ref(''),loadingDiff=ref(false)
const parts=ref(new Map()), diffPath=ref('')
const tabs=[['changes','本地更改'],['history','提交历史']]
const editable=computed(()=>!!file.value&&props.files.some(f=>f.path===file.value.path))
const partialNote=computed(()=>parts.value.size?'只提交已纳入的片段，跳过的改动保留在本机':'仅在本机提交，不会自动推送')
const mark={added:'A',modified:'M',deleted:'D',conflict:'U'}
let diffId=0
const draftKey='git:message:'+props.project.id
const active=computed(()=>!!phase.value)
const changing=computed(()=>['push','pull','commit'].includes(phase.value))
const diverged=computed(()=>!!(state.value?.ahead && state.value?.behind))
const choices=computed(()=>state.value?.changes.filter(c=>!c.disabled)||[])
const changeCount=computed(()=>(state.value?.changes.length||0)+(state.value?.hidden||0))
const limited=computed(()=>choices.value.slice(0,500))
const all=computed(()=>!!limited.value.length && !parts.value.size && limited.value.every(c=>selected.value.includes(c.path)))
const canCommit=computed(()=>!active.value && !state.value?.block && state.value?.author && selected.value.length>0 && selected.value.length<=500 && !!note.value.trim())
const remoteReady=computed(()=>!active.value && state.value?.checked && !state.value?.block)
const canPush=computed(()=>remoteReady.value && !!state.value.ahead && !state.value.behind)
const canPull=computed(()=>remoteReady.value && !!state.value.remoteHead && !changeCount.value)
const shownCommits=computed(()=>view.value==='push'?state.value.outgoing:state.value.incoming)
const commitCount=computed(()=>view.value==='push'?state.value.ahead:state.value.behind)
const label={added:'新增',modified:'修改',deleted:'删除',conflict:'冲突'}
const working={review:'正在核对提交…',status:'读取分支状态…',check:'正在检查 GitHub…',diff:'正在对比文件…',pull:'正在拉取更新…',push:'正在推送提交…',commit:'正在创建提交…'}
const heading=computed(()=>({home:'Git 同步',diff:'查看改动',push:'确认推送',pull:diverged.value?'合并远端提交':'确认拉取'})[view.value])
const statusText=computed(()=>{
  const s=state.value
  if(!s)return ''
  if(s.block)return '操作受限'
  if(!s.remoteAvailable)return '仅本地'
  if(!s.checked)return '远端待检查'
  if(!s.remoteHead)return s.remoteMissing?'远端分支已删除':s.head?'分支待发布':'尚无提交'
  if(diverged.value)return '两端都有新提交'
  return s.behind?'有更新可拉取':s.ahead?'有提交待推送':changeCount.value?'有未提交的改动':'已与 GitHub 同步'
})
const githubUrl=computed(()=>state.value?.remoteAvailable?'https://github.com/'+state.value.fullName:'')
const selectedRows=computed(()=>choices.value.filter(r=>selected.value.includes(r.path)).map(({path,version})=>parts.value.has(path)?{path,version,hunks:parts.value.get(path)}:{path,version}))
const recentDate=value=>new Date(value*1000).toLocaleString('zh-CN',{month:'short',day:'numeric',hour:'2-digit',minute:'2-digit'})
let alive=true
let initialized=false
let previousScroll=0
try{note.value=localStorage.getItem(draftKey)||''}catch{}
watch(note,v=>{try{if(v)localStorage.setItem(draftKey,v);else localStorage.removeItem(draftKey)}catch{}})
function choose(path,ids,total){
  if(active.value)return
  if(ids.length&&!selected.value.includes(path)&&selected.value.length>=500){
    showError(Error('一次最多选择 500 个文件，请分次提交。'))
    return
  }
  if(ids.length&&ids.length<total)parts.value.set(path,ids)
  else parts.value.delete(path)
  if(ids.length&&!selected.value.includes(path))selected.value=[...selected.value,path]
  if(!ids.length)selected.value=selected.value.filter(p=>p!==path)
}
function toggle(path){
  if(active.value)return
  if(parts.value.has(path)){parts.value.delete(path);return}
  selected.value=selected.value.includes(path)?selected.value.filter(p=>p!==path):[...selected.value,path]
}
function toggleAll(){
  const wasAll=all.value
  parts.value.clear()
  selected.value=wasAll?[]:limited.value.map(c=>c.path)
}
function changeView(name){
  if(view.value==='home')previousScroll=scroller.value?.scrollTop||0
  view.value=name
  nextTick(()=>{if(scroller.value)scroller.value.scrollTop=name==='home'?previousScroll:0})
}
function back(){
  if(changing.value)return
  if(view.value==='home'){
    if(tab.value==='history'){tab.value='changes';return}
    return close()
  }
  if(active.value)return
  changeView('home')
}
let closing=false
function close(immediate=false){
  if(changing.value || closing)return false
  closing=true
  const finish=()=>{
    shell.value?.close()
    if(alive)emit('close')
  }
  const anim=immediate===true?null:tween(shell.value?.firstElementChild,[
    {transform:'none',opacity:1},{transform:'translateX(32px)',opacity:0}
  ],215,'cubic-bezier(.35,0,.6,1)')
  if(anim){
    shell.value.firstElementChild.inert=true
    anim.onfinish=anim.oncancel=finish
  }else finish()
  return true
}
defineExpose({close:()=>close(true)})
async function request(action,params={}){
  const s=state.value
  const payload={action,...(s?{head:s.head,branch:s.branch,remoteHead:s.remoteHead}:{}),...params}
  const reply=await api('git',{},payload)
  if(reply.state!=='done'||!alive)throw Error('连接中断，请刷新后检查操作结果。')
  return reply.result
}
function setState(next){
  const prev=new Map(selectedRows.value.map(r=>[r.path,r.version]))
  const first=!initialized
  const oldHead=state.value?.head
  initialized=true
  state.value=next
  selected.value=next.changes.filter(r=>!r.disabled && (first?r.path===props.current:prev.get(r.path)===r.version)).map(r=>r.path)
  for(const path of parts.value.keys()){
    if(oldHead!==next.head||!selected.value.includes(path)){
      parts.value.delete(path)
      selected.value=selected.value.filter(p=>p!==path)
    }
  }
  file.value=next.changes.find(r=>r.path===(diffPath.value||props.current))||next.changes[0]||null
  emit('state',{changes:changeCount.value,ahead:next.ahead,behind:next.behind,branch:next.branch})
}
function showError(e){
  if(!alive)return
  error.value=message(e)
  if(scroller.value)scroller.value.scrollTop=0
}
async function readStatus(check=true){
  phase.value='status'
  const local=await request('status')
  setState(local)
  if(check&&local.remoteAvailable&&!local.block){
    phase.value='check'
    setState(await request('check'))
  }
}
async function refresh(){
  if(active.value)return
  error.value='';success.value=''
  if(state.value)state.value={...state.value,checked:false}
  try{await readStatus()}
  catch(e){showError(e)}
  finally{phase.value=''}
}
function inspect(row) {
  diffPath.value=row.path
  file.value=row
}
function editFile(path) {
  if(!active.value&&editable.value&&close())emit('open',path)
}
watch([tab,view],([section,screen])=>{
  reveal(scroller.value,section==='history'||screen!=='home'?9:-9,0,165)
},{flush:'post'})
watch([file,active,tab,view],async([row,blocked,which,screen])=>{
  const id=++diffId
  compare.value=null
  loadingDiff.value=false
  previewError.value=''
  if(!row||row.disabled||blocked||which!=='changes'||screen!=='home')return
  loadingDiff.value=true
  try{
    const {path,version}=row
    const diff=await request('diff',{files:[{path,version}]})
    if(id===diffId)compare.value=diff
  }catch(e){if(id===diffId)previewError.value=message(e)}
  finally{if(id===diffId)loadingDiff.value=false}
})
async function review(op){
  if(active.value)return
  error.value='';success.value=''
  if(op==='pull'&&!state.value.behind){
    await refresh()
    if(!canPull.value||error.value)return
    if(!state.value.behind){success.value='工作区已包含 GitHub 的最新提交。';return}
  }
  if(op==='pull'?!canPull.value:!canPush.value)return
  phase.value='review'
  try{
    summary.value=await request('review',{direction:op})
    changeView(op)
  }catch(e){showError(e)}
  finally{phase.value=''}
}
async function apply(op){
  if(active.value||!state.value)return
  const s=state.value
  let params={}
  if(op==='commit'){
    if(!canCommit.value)return
    params={message:note.value.trim(),files:selectedRows.value}
  }else if(op==='push'){
    if(view.value!=='push'||!canPush.value)return
    params={confirmed:true,destination:s.fullName,create:!s.remoteHead}
  }else if(op==='pull'){
    if(view.value!=='pull'||!canPull.value)return
    params={merge:diverged.value}
  }else return
  error.value='';success.value='';phase.value=op
  let done=false
  try{
    const result=await request(op,params)
    done=true
    if(op==='commit'){note.value='';selected.value=[];parts.value.clear()}
    success.value=result.message+(result.commit?' · '+result.commit.slice(0,7):'')
    if(result.updated)await props.refreshFiles()
  }catch(e){showError(e)}
  finally{
    if(alive){
      // If the operation or refresh fails, stale data must not enable push or pull.
      state.value={...state.value,checked:false}
      view.value='home'
      if(scroller.value)scroller.value.scrollTop=0
      try{
        await readStatus(done || op==='push' || op==='pull')
      }catch(e){
        if(!error.value)showError(e)
      }finally{phase.value=''}
    }
  }
}
function beforeClose(e){if(changing.value){e.preventDefault();e.returnValue=''}}
onMounted(()=>{
  window.addEventListener('beforeunload',beforeClose)
  shell.value.showModal()
  reveal(shell.value.firstElementChild,34,0,230)
  refresh()
})
onBeforeUnmount(()=>{alive=false;diffId++;window.removeEventListener('beforeunload',beforeClose)})
</script>

<template>
  <dialog class="gs-dialog review-room" ref="shell" aria-labelledby="git-heading" @cancel.prevent="back">
    <div class="review-frame">
      <header class="chapter-bar git-heading">
        <button v-if="view==='home'" class="jb-icon" @click="close" :disabled="changing" aria-label="关闭 Git 同步"><ArrowLeft/></button>
        <button class="jb-icon" v-else @click="back" :disabled="active" aria-label="返回同步面板"><ArrowLeft/></button>
        <GitBranch class="git-icon" :size="20"/>
        <h2 id="git-heading">{{view==='home'?'Git':heading}}</h2>
        <span class="shelf-divider">/</span>
        <span class="jb-slab" v-if="book"><BookCover :book="book" mini/></span>
        <strong class="one-line">{{project.name}}</strong><span class="jgrow"></span>
        <button v-if="view==='home'" class="jb-icon refresh-git" @click="refresh" :disabled="active" aria-label="刷新 Git 状态"><RefreshCw :class="{spin:active}"/></button>
        <Segmented v-if="view==='home'" label="Git 视图" class="git-tabs" v-model="tab" :options="tabs"/>
      </header>
      <div v-if="error" class="gs-alert gs-error git-feedback" role="alert"><CircleAlert/><span>{{error}}</span><button @click="refresh" v-if="!active">刷新</button></div>
      <div v-if="success" class="gs-alert gs-success git-feedback" role="status"><CircleCheck/><span>{{success}}</span><button @click="success=''" aria-label="关闭提示"><X :size="15"/></button></div>
      <div v-if="!state&&!error" class="gs-wait"><LoaderCircle class="spin"/>正在读取工作区…</div>
      <template v-if="state&&view==='home'">
        <CommitHistory v-if="tab==='history'" :request="request" :state="state" @back="tab='changes'"/>
        <template v-else>
          <div v-if="state.remoteAvailable" class="remote-bar">
            <a :href="githubUrl" target="_blank" rel="noopener noreferrer"><Github/><span class="one-line">{{project.fullName}}</span><ExternalLink/></a>
            <span class="gs-status" :class="{ok:state.checked&&!changeCount&&!state.ahead&&!state.behind}" role="status">
              <span class="gs-point"></span>{{active?working[phase]:statusText}}
            </span>
            <span class="jgrow"></span>
            <button class="jb-sub" @click="review('pull')" :disabled="!canPull" aria-label="拉取更新"><ArrowDown/>拉取<span v-if="state.behind">{{state.behind}}</span></button>
            <button :class="canPush?'jb-action':'jb-sub'" @click="review('push')" :disabled="!canPush" aria-label="推送到 GitHub"><ArrowUp/>推送<span v-if="state.ahead">{{state.ahead}}</span></button>
          </div>
          <div v-if="state.block" class="gs-alert gs-warn git-feedback"><CircleAlert/>{{state.block}}</div>
          <div v-else-if="state.checked&&changeCount&&state.behind" class="gs-alert gs-warn git-feedback">请先提交工作区的改动，再拉取并合并。</div>
          <div v-else-if="state.checked&&diverged" class="gs-alert gs-warn git-feedback">两端都有新提交，请先拉取并合并，再推送。</div>
          <div class="git-columns git-work" :class="{'no-compose':!choices.length}">
            <aside class="git-sidebar">
              <header class="git-side-head">
                <GitBranch/><b class="one-line" :title="state.branch">{{state.branch}}</b>
                <span class="jgrow"></span>
                <span>{{changeCount}} 个文件</span>
                <button class="select-all" v-if="choices.length" :disabled="active" @click="toggleAll">{{all?'取消全选':choices.length>500?'前 500 项':'全选'}}</button>
              </header>
              <div v-if="changeCount" class="change-list">
                <div v-for="r in state.changes" :key="r.path" class="change-row" :class="{chosen:r.path===file?.path}">
                  <input type="checkbox" :aria-label="'选择 '+r.path" :checked="selected.includes(r.path)" :indeterminate="parts.has(r.path)"
                    :disabled="active||!!r.disabled||(!selected.includes(r.path)&&selected.length>=500)" @change="toggle(r.path)">
                  <button :aria-label="'查看改动 '+r.path" @click="inspect(r)" :title="r.path" :aria-pressed="r.path===file?.path">
                    <span class="change-flag" :data-status="mark[r.kind]" :title="label[r.kind]">{{mark[r.kind]}}</span>
                    <span class="one-line">{{r.path}}</span><small v-if="parts.has(r.path)">部分</small><ChevronRight/>
                  </button>
                </div>
                <div v-if="state.hidden" class="git-note">另有 {{state.hidden}} 项受保护或超出上限的改动</div>
              </div>
              <div v-else class="git-empty"><CircleCheck/>工作区干净</div>
            </aside>
            <section class="git-paper">
              <GitCompare v-if="file" :key="file.path" :file="file" :diff="compare" :selected="selected.includes(file.path)"
                :picks="parts.get(file.path)" :editable="editable&&!active" :locked="active" :error="previewError"
                :loading="loadingDiff||active" @choose="choose" @open="editFile"/>
              <div v-else class="git-empty">
                <History/><strong>{{state.recent.length?'最近提交':'暂无提交'}}</strong>
                <button class="gs-entry last-commit" v-for="item in state.recent.slice(0,3)" :key="item.hash" @click="tab='history'">
                  <GitCommitHorizontal/><div><strong>{{item.subject}}</strong><small>{{item.hash.slice(0,7)}} · {{recentDate(item.timestamp)}}</small></div>
                </button>
                <button v-if="state.recent.length" class="jb-sub" @click="tab='history'">查看提交历史</button>
              </div>
            </section>
            <form v-if="choices.length" class="local-compose" @submit.prevent="apply('commit')">
              <label for="gs-message">提交说明<span>已选 {{selected.length}} / {{choices.length}}</span></label>
              <textarea id="gs-message" v-model="note" :disabled="changing" placeholder="简要说明这次改了什么" rows="2" maxlength="1800" @keydown.meta.enter.prevent="apply('commit')" @keydown.ctrl.enter.prevent="apply('commit')"></textarea>
              <button type="submit" class="jb-action" :disabled="!canCommit" aria-label="提交所选文件">
                <LoaderCircle class="spin" v-if="phase==='commit'"/><GitCommitHorizontal v-else/>{{phase==='commit'?'正在提交…':'本地提交 '+selected.length+' 个文件'}}
              </button>
              <small>{{partialNote}}</small>
              <details v-if="state.author"><summary><UserRound :size="13"/>{{state.author.name}}</summary>{{state.author.email}}</details>
            </form>
          </div>
        </template>
      </template>
      <div class="remote-confirm" v-else-if="state">
        <div class="gs-scroll" ref="scroller">
            <div class="gs-target">
              <div class="gs-target-title"><Github/><strong>{{state.fullName}}</strong>
                <span v-if="project.visibility" class="gs-visibility"><LockKeyhole :size="13" v-if="project.visibility==='private'"/><Globe2 :size="13" v-else/>{{project.visibility==='private'?'私有':'公开'}}</span>
              </div>
              <div class="gs-direction"><span>{{view==='push'?'工作区':'GitHub'}}</span><ArrowRight :size="16"/><span>{{view==='push'?'GitHub':'工作区'}}</span><span class="gs-branch"><GitBranch/><b>{{state.branch}}</b></span></div>
            </div>
            <template v-if="view==='push'">
              <div class="gs-alert gs-warn" v-if="!state.remoteHead"><CircleAlert/>{{state.remoteMissing?'GitHub 上的同名分支已被删除，推送将重新创建它。':'推送将在 GitHub 创建这个分支。'}}</div>
              <p class="gs-review">将向 GitHub 推送当前分支的全部 <b>{{state.ahead}}</b> 个待推送提交。{{changeCount?'尚未提交的改动仍保留在工作区。':''}}</p>
              <p v-if="project.visibility!=='private'" class="gs-hint">如果仓库是公开的，推送的内容和提交署名将公开可见。</p>
            </template>
            <p class="gs-review" v-else-if="diverged">将把远端的 {{state.behind}} 个提交与工作区的 {{state.ahead}} 个提交合并，生成一个合并提交。遇到冲突会停下并保留原文件。</p>
            <p class="gs-review" v-else>将拉取 {{state.behind}} 个提交并刷新工作区中的文件。</p>
            <div class="gs-history">
              <div class="gs-entry" v-for="item in shownCommits" :key="item.hash">
                <GitCommitHorizontal/><div><strong>{{item.subject}}</strong><small><code>{{item.hash.slice(0,7)}}</code> · {{recentDate(item.timestamp)}}</small></div>
              </div>
            </div>
            <p class="gs-hint" v-if="shownCommits.length<commitCount">这里只列出最近 {{shownCommits.length}} 个提交，共 {{commitCount}} 个。</p>
            <details v-if="summary" class="gs-review-files" :open="summary.total<=8">
              <summary><ChevronRight :size="16"/>文件变化 <span class="gs-count">{{summary.total}}</span></summary>
              <div class="gs-review-list">
                <div v-for="entry of summary.files" :key="entry.path"><span class="gs-type" :class="entry.kind">{{label[entry.kind]}}</span><span>{{entry.path}}</span></div>
                <p class="gs-hint" v-if="!summary.total">这些提交的最终文件内容没有差异。</p>
                <p class="gs-hint" v-else-if="summary.files.length<summary.total-summary.hidden">仅列出前 160 项。</p>
              </div>
            </details>
            <p v-if="summary?.hidden" class="gs-hint">包含 {{summary.hidden}} 个未显示的隐藏或敏感路径，确认前请核对提交历史。</p>
            <p v-if="view==='push'" class="gs-hint">文件列表展示最终差异，推送会包含这些提交的完整历史。</p>

        </div>
        <footer class="gs-footer">
          <button class="secondary" @click="back" :disabled="active">取消</button>
          <button class="primary" @click="apply(view)" :disabled="active">
            <LoaderCircle class="spin" v-if="active"/><ArrowUp v-else-if="view==='push'"/><GitMerge v-else-if="diverged"/><ArrowDown v-else/>
            {{active?working[phase]:view==='push'?'确认推送':diverged?'确认合并':'确认拉取'}}
          </button>
        </footer>
      </div>
    </div>
  </dialog>
</template>
