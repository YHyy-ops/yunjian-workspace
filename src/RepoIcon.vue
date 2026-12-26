<script setup>
import {FolderGit2, Box, CodeXml, Layers3, GitFork, Braces, FolderCode} from 'lucide-vue-next'
import BookCover from './BookCover.vue'
defineProps({book:Object,index:{type:Number,default:0}})
const icons=[FolderGit2,Box,CodeXml,Layers3,GitFork,Braces,FolderCode]
</script>
<template>
 <span v-if="book" class="repo-mini"><BookCover :book="book" mini/></span>
 <span v-else class="repo-icon" :class="'tint-'+(index%icons.length)"><component :is="icons[index%icons.length]"/></span>
</template>
