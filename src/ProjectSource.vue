<script setup>
import {nextTick,ref,watch} from 'vue'
import {FolderPlus,FolderGit2,Github,Tablet,ArrowRight,GitBranch,LoaderCircle,
  ChevronRight,LockKeyhole,Globe,Check,CircleAlert,X,Link2,BookOpen} from 'lucide-vue-next'
import Segmented from './Segmented.vue'
import BayHeading from './BayHeading.vue'
import {reveal} from './motion'
import {size} from './api'

const p=defineProps({owner:String,checked:Object,empty:Boolean,busy:Boolean,error:String})
const emit=defineEmits(['connect','browse','reset','cancel','submit','clear'])
const creating=defineModel('creating',{type:Boolean})
const url=defineModel('url',{type:String})
const localName=defineModel('name',{type:String})
const entry=ref(),field=ref()
const options=[['remote','从 GitHub 克隆',Github],['local','本地新建',Tablet]]
function focus(){
  if(!p.checked)field.value?.focus({preventScroll:true})
}
function change(source){
  if(p.busy)return
  creating.value=source==='local'
  emit('clear')
  nextTick(focus)
}
watch([creating,()=>p.checked],([local,repo])=>{
  reveal(entry.value,local||repo?8:-8,0,180)
  if(!repo)focus()
},{flush:'post'})
defineExpose({focus})
</script>
<template>
  <form @submit.prevent="emit('submit')">
    <BayHeading :icon="creating?FolderPlus:FolderGit2" :title="checked?.local?'打开已有仓库':checked?'克隆仓库':'添加仓库'"
      :kicker="creating?'本机书架':checked?'确认仓库':'我的书架'"/>
    <Segmented v-if="!checked" label="选择仓库来源" class="source-switch" :options="options"
      :model-value="creating?'local':'remote'" @update:model-value="change"/>
    <div ref="entry">
      <template v-if="creating">
        <label class="bay-field">
          <span>仓库名称</span>
          <input ref="field" v-model="localName" :disabled="busy" required placeholder="例如  读书笔记" autocomplete="off"
            maxlength="50" @input="emit('clear')">
          <BookOpen/>
        </label>
        <p class="bay-hint">保存在这台设备上，离线也能写作和创建 Git 提交。</p>
      </template>
      <template v-else-if="!checked">
        <!-- Lucian #403. A persistent field label leaves room for a pasted URL. -->
        <label class="bay-field">
          <span>GitHub 仓库地址</span>
          <input ref="field" v-model="url" :disabled="busy" required placeholder="owner/repository 或 GitHub HTTPS 地址"
            autocomplete="off" autocorrect="off" autocapitalize="none" spellcheck="false" @input="emit('clear')" maxlength="512">
          <Link2/>
          <button v-if="url" type="button" class="icon" aria-label="清空地址" :disabled="busy" @click="url='';emit('clear');focus()"><X/></button>
        </label>
        <p class="bay-hint">公开仓库可直接克隆。{{owner?'私有仓库需在令牌授权范围内。':'私有仓库请先连接账号。'}}</p>
        <button type="button" class="bay-row" :disabled="busy" :aria-label="owner?'浏览已授权仓库':'连接 GitHub'" @click="emit(owner?'browse':'connect')">
          <span v-if="owner" class="account-initial">{{owner.slice(0,1).toUpperCase()}}</span><Github class="tile-icon" v-else/>
          <span><b>{{owner?'浏览已授权仓库':'连接 GitHub'}}</b>
            <small class="one-line">{{owner?'@'+owner:'从账号选择仓库，或同步私有项目'}}</small>
          </span>
          <ChevronRight/>
        </button>
      </template>
      <template v-else>
        <section class="repo-pass">
          <div><Github/><strong>{{checked.fullName}}</strong><span class="checked-repo"><Check/></span></div>
          <div>
            <span v-if="checked.visibility"><LockKeyhole v-if="checked.visibility==='private'"/><Globe v-else/>{{checked.visibility==='private'?'私有':'公开'}}</span>
            <span v-if="checked.branch"><GitBranch/>{{checked.branch}}</span>
            <span v-if="checked.size>0">约 {{size(checked.size*1024)}}</span>
          </div>
        </section>
        <p v-if="empty">这是一个空仓库。克隆后可以新建第一个文件。</p>
        <p v-else>{{checked.local?'书架上已有本地副本，可以继续上次的工作。':'将默认分支和提交历史下载到本机，GitHub 上的原仓库会保持不变。'}}</p>
      </template>
      <div class="repo-warning" v-if="error" role="alert"><CircleAlert/>{{error}}</div>
    </div>
    <div class="dialog-actions">
      <button v-if="checked" type="button" class="secondary" @click="emit('reset')" :disabled="busy">换个地址</button>
      <button v-else type="button" class="secondary" @click="emit('cancel')" :disabled="busy">取消</button>
      <button v-if="creating" class="primary" :disabled="busy||!localName.trim()" type="submit">
        <LoaderCircle v-if="busy" class="spin"/>{{busy?'正在创建':'创建并打开'}}<ArrowRight v-if="!busy"/>
      </button>
      <button v-else class="primary" :disabled="busy||(!checked&&!url.trim())" type="submit">
        <LoaderCircle v-if="busy" class="spin"/>{{busy?(checked?'正在打开':'正在检查'):checked?(checked.local?'直接打开':'克隆并打开'):'检查仓库'}}<ArrowRight v-if="!busy"/>
      </button>
    </div>
  </form>
</template>
