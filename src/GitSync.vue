<script setup>
import {ref,shallowRef,computed,inject,nextTick,onMounted,onBeforeUnmount,watch} from 'vue'
import {GitBranch, GitCommitHorizontal, Github, GitMerge, ArrowDown, ArrowUp, ArrowRight, ChevronLeft, ChevronRight, RefreshCw, X, Check, CircleCheck, CircleAlert, CloudCheck, LoaderCircle, LockKeyhole, ExternalLink, History, Files, FileDiff, UserRound, Plus, Minus, SquarePen, Globe2} from 'lucide-vue-next'
import {base,message} from './api'
import './sync.css'

const props=defineProps({project:Object,current:String,refreshFiles:Function})
const emit=defineEmits(['close','state'])
const {api}=inject('workspace')
const shell=ref(),scroller=ref(),state=shallowRef(null),phase=ref(''),view=ref('home'),selected=ref([])
const note=ref(''),error=ref(''),success=ref(''),compare=shallowRef(null),file=ref(null)
const summary=shallowRef(null)
const draftKey='git:message:'+props.project.id
const active=computed(()=>!!phase.value)
const changing=computed(()=>['push','pull','commit'].includes(phase.value))
const diverged=computed(()=>!!(state.value?.ahead && state.value?.behind))
const choices=computed(()=>state.value?.changes.filter(c=>!c.disabled)||[])
const changeCount=computed(()=>(state.value?.changes.length||0)+(state.value?.hidden||0))
const all=computed(()=>!!choices.value.length && choices.value.every(c=>selected.value.includes(c.path)))
const canCommit=computed(()=>!active.value && !state.value?.block && state.value?.author && selected.value.length>0 && !!note.value.trim())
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
const selectedRows=computed(()=>choices.value.filter(r=>selected.value.includes(r.path)).map(({path,version})=>({path,version})))
const recentDate=value=>new Date(value*1000).toLocaleString('zh-CN',{month:'short',day:'numeric',hour:'2-digit',minute:'2-digit'})
let alive=true
let initialized=false
let previousScroll=0
try{note.value=localStorage.getItem(draftKey)||''}catch{}
watch(note,v=>{try{if(v)localStorage.setItem(draftKey,v);else localStorage.removeItem(draftKey)}catch{}})
function toggle(path){
  selected.value=selected.value.includes(path)?selected.value.filter(p=>p!==path):[...selected.value,path]
}
function toggleAll(){
  selected.value=all.value?[]:choices.value.slice(0,500).map(c=>c.path)
}
function changeView(name){
  if(view.value==='home')previousScroll=scroller.value?.scrollTop||0
  view.value=name
  nextTick(()=>{if(scroller.value)scroller.value.scrollTop=name==='home'?previousScroll:0})
}
function back(){
  if(changing.value)return
  if(view.value==='home')return close()
  if(active.value)return
  changeView('home')
}
function close(){
  if(changing.value)return false
  shell.value?.close()
  emit('close')
  return true
}
defineExpose({close})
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
  initialized=true
  state.value=next
  selected.value=next.changes.filter(r=>!r.disabled && (first?r.path===props.current:prev.get(r.path)===r.version)).map(r=>r.path)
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
async function inspect(row){
  if(active.value||row.disabled)return
  error.value='';success.value='';phase.value='diff'
  try{
    const {path,version}=row
    compare.value=await request('diff',{files:[{path,version}]})
    file.value=row
    changeView('diff')
  }catch(e){showError(e)}
  finally{phase.value=''}
}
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
    if(op==='commit'){note.value='';selected.value=[]}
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
  refresh()
})
onBeforeUnmount(()=>{alive=false;window.removeEventListener('beforeunload',beforeClose)})
</script>

<template>
  <dialog class="gs-dialog" ref="shell" aria-labelledby="git-heading" @cancel.prevent="back" @click.self="close">
    <div class="gs-frame">
      <header class="gs-header">
        <button v-if="view!=='home'" class="icon gs-back" aria-label="返回同步面板" @click="back" :disabled="active"><ChevronLeft/></button>
        <div v-else class="gs-emblem"><GitBranch/></div>
        <div class="gs-label">
          <h2 id="git-heading">{{heading}}</h2>
          <a class="one-line" v-if="githubUrl" :href="githubUrl" target="_blank" rel="noopener noreferrer">{{project.fullName}} <ExternalLink :size="12"/></a>
          <span class="one-line" v-else>{{project.fullName}}</span>
        </div>
        <button class="icon" v-if="view==='home'" @click="refresh" :disabled="active" aria-label="刷新 Git 状态" title="刷新 Git 状态"><RefreshCw :class="{spin:active}"/></button>
        <button class="icon" @click="close" :disabled="changing" aria-label="关闭 Git 同步"><X/></button>
      </header>
      <div class="gs-scroll" ref="scroller">
        <div v-if="error" class="gs-alert gs-error" role="alert"><CircleAlert/><span>{{error}}</span><button @click="refresh" v-if="!active">刷新</button></div>
        <div v-if="success" class="gs-alert gs-success" role="status"><CircleCheck/><span>{{success}}</span></div>
        <div v-if="!state&&!error" class="gs-wait"><LoaderCircle class="spin"/>正在读取工作区…</div>
        <template v-if="state">
          <template v-if="view==='home'">
            <div class="gs-branch-box">
              <div class="gs-branch-line">
                <span class="gs-branch" :title="state.branch"><GitBranch/><strong class="one-line">{{state.branch}}</strong></span>
                <span class="gs-status" :class="{ok:state.checked&&!state.behind&&!state.ahead&&!changeCount&&state.remoteHead&&!state.block}" role="status">
                  <template v-if="active"><LoaderCircle class="spin"/>{{working[phase]}}</template>
                  <template v-else><span class="gs-point"></span>{{statusText}}</template>
                </span>
              </div>
              <div v-if="state.remoteAvailable" class="gs-actions">
                <button class="secondary" @click="review('pull')" :disabled="!canPull" aria-label="拉取更新">
                  <ArrowDown/>拉取更新<span v-if="state.behind" class="gs-number">{{state.behind}}</span>
                </button>
                <button :class="canPush?'primary':'secondary'" @click="review('push')" :disabled="!canPush" aria-label="推送到 GitHub">
                  <ArrowUp/>推送到 GitHub<span v-if="state.ahead" class="gs-number">{{state.ahead}}</span>
                </button>
              </div>
            </div>
            <div v-if="state.block" class="gs-alert gs-warn"><CircleAlert/>{{state.block}}</div>
            <p class="gs-hint" v-else-if="state.checked && changeCount && state.behind">GitHub 有新的提交。请先提交工作区的改动，再拉取并合并。</p>
            <p class="gs-hint" v-else-if="state.checked && diverged">两端都有新提交。请先拉取并合并，再推送。</p>
            <p class="gs-hint" v-else-if="state.checked && !state.remoteHead && !state.head">在工作区保存文件并创建首次提交，就可以发布这个分支。</p>
            <div v-if="state.checked && (state.behind||state.ahead)" class="gs-queues">
              <button v-if="state.behind" class="gs-queue" @click="review('pull')" :disabled="!canPull">
                <ArrowDown/><span>待拉取 {{state.behind}} 个提交</span><small class="one-line">{{state.incoming[0]?.subject}}</small><ChevronRight/>
              </button>
              <button v-if="state.ahead" class="gs-queue" @click="review('push')" :disabled="!canPush">
                <ArrowUp/><span>待推送 {{state.ahead}} 个提交</span><small class="one-line">{{state.outgoing[0]?.subject}}</small><ChevronRight/>
              </button>
            </div>
            <div class="gs-subhead"><Files/><h3>工作区改动</h3><span class="gs-count">{{changeCount}}</span>
              <button class="gs-select-all" v-if="choices.length" :disabled="active" @click="toggleAll">{{all?'取消全选':choices.length>500?'选择前 500 项':'全选'}}</button>
            </div>
            <div v-if="!changeCount" class="gs-clean">
              <span><CloudCheck/></span><div><strong>工作区干净</strong><p>没有需要提交的改动</p></div>
            </div>
            <div class="gs-changes" v-if="state.changes.length">
              <div class="gs-change" v-for="row in state.changes" :key="row.path" :class="{picked:selected.includes(row.path)}">
                <button class="gs-choice" role="checkbox" :aria-label="'选择 '+row.path" :aria-checked="selected.includes(row.path)" :disabled="!!row.disabled || changing" @click="toggle(row.path)">
                  <span><Check v-if="selected.includes(row.path)" :size="14"/></span>
                </button>
                <button class="gs-diffrow" :title="row.path" :aria-label="'查看改动 '+row.path" @click="inspect(row)" :disabled="!!row.disabled||active">
                  <div class="gs-file-text">
                    <strong>{{base(row.path)}}</strong>
                    <small v-if="row.path.includes('/')">{{row.path.slice(0,row.path.lastIndexOf('/'))}}</small>
                    <small v-if="row.disabled">{{row.disabled}}</small>
                  </div>
                  <span class="gs-staged" v-if="row.staged&&!row.disabled">已暂存</span>
                  <span class="gs-type" :class="row.kind">{{label[row.kind]}}</span><ChevronRight :size="16"/>
                </button>
              </div>
            </div>
            <p v-if="state.hidden" class="gs-hint">另有 {{state.hidden}} 项未列出，可能涉及隐藏文件、敏感路径或列表上限。这些文件不会被选中。</p>
            <form v-if="choices.length && !state.block" class="gs-compose" @submit.prevent="apply('commit')">
              <div class="gs-subhead"><SquarePen/><h3><label for="gs-message">提交说明</label></h3>
                <span class="gs-selection">已选 {{selected.length}} / {{choices.length}}</span>
              </div>
              <textarea id="gs-message" v-model="note" :disabled="changing" placeholder="简要说明这次改了什么" rows="2" maxlength="1800" @keydown.meta.enter.prevent="apply('commit')" @keydown.ctrl.enter.prevent="apply('commit')"></textarea>
              <div class="gs-compose-foot">
                <span v-if="state.author" class="gs-author"><UserRound :size="15"/><span><strong>{{state.author.name}}</strong><small>{{state.author.email}}</small></span></span>
                <span v-else>请先配置 Git 署名</span>
                <button type="submit" class="primary" :disabled="!canCommit" aria-label="提交所选文件">
                  <LoaderCircle v-if="phase==='commit'" class="spin"/><GitCommitHorizontal v-else/>提交所选{{selected.length?' ('+selected.length+')':''}}
                </button>
              </div>
            </form>
            <div class="gs-subhead gs-history-head" v-if="state.recent.length"><History/><h3>最近提交</h3></div>
            <div class="gs-history">
              <div class="gs-entry" v-for="item of state.recent" :key="item.hash">
                <GitCommitHorizontal/><div><strong>{{item.subject}}</strong><small><code>{{item.hash.slice(0,7)}}</code> · {{recentDate(item.timestamp)}}</small></div>
              </div>
            </div>
          </template>
          <template v-else-if="view==='diff'">
            <div class="gs-path"><FileDiff/><span>{{file.path}}</span><strong v-if="compare.lines" class="gs-tally"><b>+{{compare.plus}}</b> −{{compare.minus}}</strong></div>
            <div v-if="compare.notice" class="gs-alert"><CircleAlert/>{{compare.notice}}</div>
            <div class="gs-code" v-else>
              <div v-for="(line,i) of compare.lines" :key="i" :class="{'gs-in':line[0]==='+','gs-out':line[0]==='-','gs-at':line.startsWith('@@')}">{{line||' '}}</div>
            </div>
            <p v-if="compare.truncated" class="gs-hint">预览最多显示前 520 行，每行最多 1800 个字符。提交时将包含该文件的全部改动。</p>
          </template>
          <template v-else>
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
          </template>
        </template>
      </div>
      <footer class="gs-footer" v-if="view==='home'"><span>{{state?.remoteAvailable?'保存后才能提交，确认推送后才会更新 GitHub。':'本地仓库的提交保存在这台平板上，请定期导出重要文件。'}}</span></footer>
      <footer class="gs-footer gs-confirm" v-else>
        <button class="secondary" @click="back" :disabled="active">{{view==='diff'?'返回':'取消'}}</button>
        <button v-if="view==='diff'" class="primary" @click="toggle(file.path);back()">
          <Minus v-if="selected.includes(file.path)"/><Plus v-else/>{{selected.includes(file.path)?'取消选择':'选择此文件'}}
        </button>
        <button v-else class="primary" @click="apply(view)" :disabled="active">
          <LoaderCircle class="spin" v-if="active"/><ArrowUp v-else-if="view==='push'"/><GitMerge v-else-if="diverged"/><ArrowDown v-else/>
          {{active?working[phase]:view==='push'?'确认推送':diverged?'确认合并':'确认拉取'}}
        </button>
      </footer>
    </div>
  </dialog>
</template>
