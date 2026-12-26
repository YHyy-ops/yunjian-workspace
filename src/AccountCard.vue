<script setup>
import {Github,KeyRound,CircleCheck,ShieldCheck,FileDown,CloudUpload,ExternalLink,ChevronRight,
  GitBranch,LoaderCircle,LogOut,RefreshCw,TriangleAlert,ArrowRight} from 'lucide-vue-next'
import BayHeading from './BayHeading.vue'
import {timeAgo} from './books'

defineProps({
  owner:String,remote:Number,localClones:Number,refreshed:Number,busy:Boolean,loading:Boolean,
  error:String,confirm:Boolean,feedback:String,returnLabel:String
})
const emit=defineEmits(['connect','disconnect','confirm','refresh','browse','return'])
const tokenLink='https://github.com/settings/personal-access-tokens/new?name=Yunjian%20Workspace&contents=write&metadata=read'
</script>

<template>
  <!-- Lucian #408 / #054 / #062. Account identity is local. No remote avatar
       requests, and no credential field in the WebView, even during a retry. -->
  <BayHeading :owner="owner" :icon="Github" :title="owner?'@'+owner:'连接 GitHub'"
    :kicker="owner?'GitHub 账号':'仓库访问'"/>
  <template v-if="confirm">
    <h3>断开此设备上的连接？</h3>
    <p>将清除本机令牌和授权列表。已克隆的仓库、草稿和未推送的提交都会保留。</p>
    <div v-if="error" class="repo-warning" role="alert"><TriangleAlert/>{{error}}</div>
    <div class="dialog-actions">
      <button class="secondary" :disabled="busy" @click="emit('confirm',false)">取消</button>
      <button class="primary warning" :disabled="busy" @click="emit('disconnect')"><LogOut/>确认断开</button>
    </div>
  </template>
  <template v-else>
    <template v-if="owner">
      <div class="identity-state">
        <span><CircleCheck/>已在本机连接</span>
        <button class="icon" title="刷新授权仓库" aria-label="刷新授权仓库" :disabled="busy||loading" @click="emit('refresh')"><RefreshCw :class="{spin:loading}"/></button>
      </div>
      <button class="bay-row" @click="emit('browse')" :disabled="busy" aria-label="浏览已授权仓库">
        <GitBranch class="tile-icon"/>
        <span><b>浏览已授权仓库</b>
          <small>{{loading?'正在获取仓库列表…':refreshed?remote+' 个可添加 · '+timeAgo(refreshed)+'刷新':'点击刷新获取列表'}}</small>
        </span>
        <ChevronRight/>
      </button>
      <p class="identity-note">Git 提交使用该账号的用户名和 GitHub 隐私邮箱。此设备有 {{localClones}} 个 GitHub 仓库副本。</p>
    </template>
    <template v-else>
      <p class="bay-lede">选择要带到书架上的仓库。私有仓库和推送需要授权，公开仓库可直接克隆。</p>
      <div class="access-list">
        <div><FileDown/><span><b>阅读和拉取</b><small>仅选需要的仓库，Contents 设为只读。</small></span></div>
        <div><CloudUpload/><span><b>提交并推送</b><small>在 GitHub 上把 Contents 设为读写。</small></span></div>
      </div>
      <a class="inline-link" :href="tokenLink" target="_blank" rel="noopener noreferrer">在 GitHub 创建细粒度令牌 <ExternalLink/></a>
    </template>
    <div class="credential-note"><ShieldCheck/>令牌由 Android Keystore 加密保存在本机</div>
    <div v-if="feedback" class="connected-ok" role="status"><CircleCheck/>{{feedback}}</div>
    <div v-if="error" class="repo-warning" role="alert"><TriangleAlert/>{{error}}</div>
    <div class="dialog-actions account-actions">
      <button v-if="owner" class="disconnect" :disabled="busy" @click="emit('confirm',true)"><LogOut/>断开连接</button>
      <button v-else-if="returnLabel" class="secondary" :disabled="busy" @click="emit('return')">返回</button>
      <button class="primary" :disabled="busy" @click="emit('connect')">
        <LoaderCircle v-if="busy" class="spin"/><KeyRound v-else/>{{busy?'正在验证':owner?'更换令牌':'输入令牌'}}
      </button>
    </div>
    <button class="return-action" v-if="owner&&returnLabel" :disabled="busy" @click="emit('return')">{{returnLabel}}<ArrowRight/></button>
  </template>
</template>
