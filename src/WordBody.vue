<script setup>
import { inject, ref, nextTick } from 'vue'
import { Minus, Plus, X } from 'lucide-vue-next'

// Only the local asset handler can supply image data. Document text is always
// rendered as text nodes, including runs, table cells, alt text and hyperlinks.
const props = defineProps({ doc: { type:Object, required:true } })
const {endpoint} = inject('workspace')
const failed = ref(new Set())
const lightbox = ref(), enlarged = ref(null), zoom = ref(1)
const imageURL = b => endpoint('wordImage',props.doc.path,{entry:b.image,v:props.doc.modified})
const paragraph = level => ['p','h1','h2','h3','h4','h5','h6'][level] || 'p'

async function enlarge(block) {
  enlarged.value=block
  zoom.value=1
  await nextTick()
  lightbox.value?.showModal()
}
function close(){
  lightbox.value?.close()
  enlarged.value=null
}
</script>

<template>
  <p v-if="!doc.blocks.length" class="word-note">没有可预览的正文，可导出原文件后查看。</p>
  <template v-for="(block,i) in doc.blocks" :key="i">
    <div class="table-wrap" :data-line="i+1" v-if="block.rows" tabindex="0">
      <table><tbody>
        <tr v-for="(row,r) in block.rows" :key="r">
          <td v-for="(cell,c) in row" :key="c">{{cell}}</td>
        </tr>
      </tbody></table>
    </div>
    <figure v-else-if="block.image" class="word-figure" :data-line="i+1">
      <figcaption v-if="failed.has(block.image)">{{block.alt || '插图'}} · 图片无法显示</figcaption>
      <button v-else type="button" aria-label="放大文档插图" @click="enlarge(block)">
        <img :src="imageURL(block)" :alt="block.alt||'文档插图'" decoding="async" loading="lazy"
          @error="failed.add(block.image)">
      </button>
    </figure>
    <component v-else :is="paragraph(block.level)" :data-line="i+1"
      :data-target="block.level ? block.text : undefined"
      :class="{'word-center':block.align==='center','word-right':block.align==='right'}">
      <template v-if="block.runs?.length"><span v-for="(run,r) in block.runs" :key="r"
        :class="{bold:run.bold,italic:run.italic,underline:run.underline,super:run.script==='super',sub:run.script==='sub'}">{{run.text}}</span></template>
      <template v-else>{{block.text}}</template>
    </component>
  </template>
  <p v-if="doc.limited&&doc.blocks.length" class="word-note">部分内容未能呈现，可导出原文件后查看。</p>
  <Teleport to="body">
    <dialog ref="lightbox" class="word-picture" aria-label="文档插图" @cancel.prevent="close" @click.self="close">
      <template v-if="enlarged">
        <div class="word-stage" @click.self="close">
          <img :src="imageURL(enlarged)" :alt="enlarged.alt||'文档插图'" :style="{width:zoom*100+'%',maxHeight:zoom*100+'%'}">
        </div>
        <footer>
          <button class="icon" aria-label="缩小插图" :disabled="zoom<=1" @click="zoom-=.5"><Minus/></button>
          <button class="zoom-value" aria-label="重置插图大小" @click="zoom=1">{{zoom*100}}%</button>
          <button class="icon" aria-label="放大插图" :disabled="zoom>=4" @click="zoom+=.5"><Plus/></button>
          <button class="icon" aria-label="关闭插图" @click="close"><X/></button>
        </footer>
      </template>
    </dialog>
  </Teleport>
</template>

<style>
.word-paper .word-note{font:14px/1.7 var(--sans);color:var(--sub);padding:14px 16px;background:var(--subtle);border-radius:8px}
.word-paper :is(p,h1,h2,h3,h4,h5,h6,td){white-space:pre-wrap;tab-size:4}
.word-paper .bold{font-weight:700}
.word-paper .italic{font-style:italic}
.word-paper .underline{text-decoration:underline}
.word-paper .super,.word-paper .sub{font-size:.75em;line-height:0}
.word-paper .super{vertical-align:super}
.word-paper .sub{vertical-align:sub}
.word-paper .word-center{text-align:center}
.word-paper .word-right{text-align:right}
.word-paper h2:is(.word-center,.word-right){padding:0}
.word-paper h2:is(.word-center,.word-right)::before{display:none}
.word-paper td{font-family:var(--sans)}
.word-paper tr:first-child td{border-top:0;color:var(--ink);background:var(--muted)}
.word-figure{display:flex;justify-content:center;margin:1em 0 1.5em}
.word-figure button{max-width:100%;padding:0;cursor:zoom-in}
.word-figure img{max-width:100%}
.word-figure figcaption{font:14px/1.6 var(--sans);color:var(--sub)}
.word-picture{width:94vw;height:90vh;max-width:none;max-height:none;background:var(--surface);
  border:none;padding:0;border-radius:16px;margin:auto;color:var(--ink)}
.word-picture[open]{display:flex;flex-direction:column}
.word-picture::backdrop{background:#090f23ae}
.word-stage{overflow:auto;flex:1;min-height:0;display:grid;align-items:center;background:var(--canvas)}
.word-stage img{display:block;object-fit:contain;max-width:none;min-width:0}
.word-picture footer{display:flex;justify-content:center;gap:6px;align-items:center;padding:6px}
.word-picture .icon{width:44px;height:44px}
</style>
