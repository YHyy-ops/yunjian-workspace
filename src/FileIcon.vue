<script setup>
import { FileText, File, FileImage, FileCode2, FileSpreadsheet, NotebookPen } from 'lucide-vue-next'
defineProps({file:Object, size:{type:Number,default:18}})
</script>
<template>
  <svg v-if="file.kind==='pdf'" :width="size" :height="size" class="file-pdf" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round">
    <path d="M5 9V4a2 2 0 0 1 2-2h8.5L21 7.5V20a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-.5M15 2v6h6"/>
    <path stroke-width="1.5" stroke-linecap="round" d="M2 17v-5h1.6a1.47 1.47 0 1 1 0 2.94H2M8 12h1a2.5 2.5 0 0 1 0 5H8zM14.5 17v-5h3M14.5 14.5h2.2"/>
  </svg>
  <NotebookPen v-else-if="file.badge==='笔记'" class="file-notes" :size="size"/>
  <FileText v-else-if="file.kind==='md'" class="file-md" :size="size"/>
  <FileImage v-else-if="file.kind==='image'" class="file-image" :size="size"/>
  <FileSpreadsheet v-else-if="file.path.endsWith('.csv')" class="file-sheet" :size="size"/>
  <FileCode2 class="file-code" v-else-if="file.kind==='text'" :size="size"/>
  <File v-else :size="size"/>
</template>
