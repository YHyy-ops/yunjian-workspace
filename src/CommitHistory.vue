<script setup>
import {computed,ref,shallowRef,watch,onBeforeUnmount} from 'vue'
import {ArrowLeft,GitBranch,GitCommitHorizontal,History,LoaderCircle} from 'lucide-vue-next'
import GitCompare from './GitCompare.vue'
import {date,message} from './api'
import {timeAgo} from './books'
const props=defineProps({request:Function,state:Object})
defineEmits(['back'])
const entries=shallowRef([]), commit=shallowRef(null), summary=shallowRef(null), path=ref('')
const file=computed(()=>summary.value?.files.find(f=>f.path===path.value))
const diff=shallowRef(null), error=ref(''), loading=ref(false), more=ref(false)
const labels={modified:'修改',added:'新增',deleted:'删除'}
let generation=0
async function load(args,done){
  const id=++generation
  error.value=''
  loading.value=true
  try {
    const result=await props.request('history',args)
    if(id===generation)done(result)
  } catch(e){if(id===generation)error.value=message(e)}
  finally{if(id===generation)loading.value=false}
}
function showFile(name) {
  path.value=name
  diff.value=null
  if(name)load({hash:commit.value.hash,path:name},data=>diff.value=data)
}
function inspect(c) {
  commit.value=c
  summary.value=null
  path.value=''
  diff.value=null
  if(c)load({hash:c.hash},data=>{
    summary.value=data
    if(data.files.length)showFile(data.files[0].path)
  })
}
watch(()=>props.state.head,()=>{
  entries.value=[]
  inspect(null)
  load({},data=>{
    entries.value=data.entries
    more.value=data.more
    inspect(entries.value[0])
  })
},{immediate:true})
onBeforeUnmount(()=>generation++)
</script>
<template>
  <div class="git-columns git-past">
    <aside class="git-sidebar">
      <header class="git-side-head"><GitBranch/><b class="one-line">{{state.branch}}</b><span class="jgrow"></span>{{more?'最近 ':''}}{{entries.length}} 条提交</header>
      <div class="commit-log" v-if="entries.length">
        <button class="gs-entry" v-for="c of entries" :key="c.hash" @click="inspect(c)" :aria-pressed="c===commit">
          <i></i><span><strong>{{c.subject||'无标题'}}</strong><small><code>{{c.hash.slice(0,7)}}</code>{{timeAgo(c.timestamp*1000)}}</small></span>
        </button>
      </div>
      <div v-else class="git-empty"><History/>{{loading?'正在读取历史…':'暂无提交'}}</div>
      <button class="jb-sub history-back" @click="$emit('back')"><ArrowLeft/>本地更改</button>
    </aside>
    <section class="git-paper past-paper">
      <div class="commit-heading" v-if="commit">
        <div><GitCommitHorizontal :size="17"/><code>{{commit.hash.slice(0,7)}}</code><time>{{date(commit.timestamp*1000)}}</time></div>
        <strong>{{commit.subject}}</strong>
        <label v-if="summary?.files.length>1">
          <select aria-label="历史提交中的文件" :value="path" @change="showFile($event.target.value)">
            <option v-for="f in summary.files" :key="f.path" :value="f.path">{{labels[f.kind]}} · {{f.path}}</option>
          </select>
        </label>
        <small v-if="summary?.merge">与第一个父提交对比</small>
        <small v-if="summary && summary.files.length<summary.total">已列出 {{summary.files.length}} / {{summary.total}} 个文件，受保护路径或超出上限的文件已隐藏。</small>
      </div>
      <div class="git-empty" v-if="error">{{error}}</div>
      <GitCompare v-else-if="file" :file="file" :diff="diff" :loading="loading" history/>
      <div class="git-empty" v-else-if="loading"><LoaderCircle class="spin"/>正在读取历史…</div>
      <div class="git-empty" v-else>{{commit?'没有可见的文件变化':'本机提交将显示在这里'}}</div>
    </section>
  </div>
</template>
