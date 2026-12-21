<script setup>
import {FolderGit2, Box, CodeXml, Layers3, GitFork, Braces, FolderCode} from 'lucide-vue-next'
defineProps({project:Object,index:{type:Number,default:0}})
const icons=[FolderGit2,Box,CodeXml,Layers3,GitFork,Braces,FolderCode]
</script>
<template>
 <span class="repo-icon" :class="'tint-'+(index%icons.length)"><component :is="icons[index%icons.length]"/></span>
</template>
