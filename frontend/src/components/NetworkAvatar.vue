<template>
  <span class="avatar">
    <img v-if="src" :src="src" alt="" draggable="false" />
    <i v-else :style="face(portraitOf(person))"></i>
  </span>
</template>
<script setup>
import { computed } from 'vue'
import { imageSrc, face, portraitOf } from '../domain/characterImages.js'
const props = defineProps({ person: { type: Object, required: true } })
const src = computed(() => imageSrc(props.person, 'avatar'))
</script>
<style scoped>
.avatar { display:block; position:relative; width:46px; height:46px; border-radius:12px; overflow:hidden; flex:none; pointer-events:none; }
img { width:100%;height:100%;object-fit:cover;object-position:center 35%; }
i { position:absolute;inset:-1%; background-image:url('../assets/portraits.png'); background-size:300% 300%; }
</style>