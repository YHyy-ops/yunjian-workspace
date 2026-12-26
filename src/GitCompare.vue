<script setup>
import {computed,ref,watch,nextTick} from 'vue'
import {Check, ChevronDown, ChevronUp, FileDiff, LoaderCircle, Pencil} from 'lucide-vue-next'
import {base} from './api'

// Lucian #127. An inclusion changes only this commit's selection. Even a
// skipped line stays visible for review and is never discarded from disk.
const props=defineProps({
  file:Object, diff:Object, locked:Boolean, selected:Boolean, picks:Array, history:Boolean,
  error:String, editable:Boolean, loading:Boolean
})
const emit=defineEmits(['choose','open'])
const position=ref(0), paper=ref()
const hunks=computed(()=>props.diff?.hunks?.map(h=>{
  let old=h.old,next=h.next
  const rows=props.diff.lines.slice(h.start,h.end).map(raw=>{
    const op=raw[0]
    const marker=op==='\\'
    return {op,old:op==='+'||marker?'':old++,next:op==='-'||marker?'':next++,text:raw.slice(1)}
  })
  return {...h,rows}
})||[])
const partial=computed(()=>!!props.diff?.partial&&!props.history)
const included=id=>props.picks?props.picks.includes(id):props.selected
const count=computed(()=>partial.value?hunks.value.length:1)
const current=computed(()=>included(position.value))
function navigate(i) {
  if(i<0||i>=hunks.value.length)return
  position.value=i
  const el=paper.value?.children[i]
  if(el)paper.value.scrollTop=el.offsetTop
}
watch(()=>props.diff,()=>{position.value=0;nextTick(()=>{if(paper.value)paper.value.scrollTop=0})})
function choose(on) {
  if(props.locked||props.history)return
  const ids=partial.value?hunks.value.filter(h=>h.id===position.value?on:included(h.id)).map(h=>h.id):on?[0]:[]
  emit('choose',props.file.path,ids,count.value)
}
</script>

<template>
  <article class="patch-view">
    <header class="patch-title">
      <FileDiff :size="17"/>
      <strong class="one-line" :title="file.path">{{base(file.path)}}</strong>
      <span class="jgrow"></span>
      <span v-if="diff?.lines" class="patch-tally"><b>+{{diff.plus}}</b> −{{diff.minus}}</span>
      <button v-if="editable" class="jb-icon" aria-label="打开改动文件" @click="emit('open',file.path)"><Pencil/></button>
    </header>
    <div class="git-empty" v-if="error||file.disabled||loading||diff?.notice||!diff">
      <LoaderCircle class="spin" v-if="loading"/>
      {{error||file.disabled||diff?.notice||(loading?'正在读取差异…':'暂无差异')}}
      <small v-if="diff?.notice&&!history">勾选后会按整个文件提交</small>
    </div>
    <template v-else>
      <div class="patch-lines" ref="paper" tabindex="0" aria-label="逐行差异">
        <section v-for="h in hunks" :key="h.id" class="patch-hunk" :class="{skipped:!history&&!included(h.id),reviewing:partial&&position===h.id}" @click="position=h.id">
          <button class="patch-mark" v-if="hunks.length>1" @click="position=h.id" :aria-label="'审阅第 '+(h.id+1)+' 处'">
            <span>@@ −{{h.old}} +{{h.next}}</span>
            <span v-if="partial">{{included(h.id)?'已纳入':'已跳过'}} · {{h.id+1}} / {{count}}</span>
          </button>
          <div v-for="(line,i) in h.rows" :key="i" class="patch-line" :class="{'gs-in':line.op==='+','gs-out':line.op==='-'}">
            <span>{{line.old}}</span><span>{{line.next}}</span><b>{{line.op}}</b><code>{{line.text||' '}}</code>
          </div>
        </section>
        <p class="patch-note" v-if="diff.truncated">预览最多显示前 520 行，每行最多 1800 个字符。{{history?'':'请选择整个文件提交。'}}</p>
      </div>
    </template>
    <footer v-if="!history&&diff&&!error&&!file.disabled" class="patch-decide">
      <template v-if="partial">
        <button class="patch-step" aria-label="上一处改动" :disabled="!position" @click="navigate(position-1)"><ChevronUp/></button>
        <b class="patch-current">{{position+1}} / {{count}}</b>
        <button class="patch-step" aria-label="下一处改动" :disabled="position===count-1" @click="navigate(position+1)"><ChevronDown/></button>
      </template>
      <span class="patch-decision" v-else>{{current?'已纳入本次提交':'保留在本机'}}</span>
      <span class="jgrow"></span>
      <button class="keep-patch" :aria-label="partial?'纳入这处改动':'纳入整个文件'" :aria-pressed="current" :disabled="locked" @click="choose(true)"><Check v-if="current"/>{{partial?'纳入提交':'纳入文件'}}</button>
      <button class="skip-patch" :aria-label="partial?'本次跳过这处改动':'本次跳过整个文件'" :aria-pressed="!current" :disabled="locked" @click="choose(false)">本次跳过</button>
    </footer>
  </article>
</template>
