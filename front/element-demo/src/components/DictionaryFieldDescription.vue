<template>
  <div v-if="values.length" class="dictionary-enum-values" tabindex="0"
       aria-label="横向滚动查看枚举值" @wheel="scrollValues">
    <span v-for="(entry, index) in values" :key="index" class="dictionary-enum-entry">
      {{ entry.value }}={{ entry.name }}
    </span>
  </div>
  <span v-else class="dictionary-field-description" :title="description">{{ description }}</span>
</template>

<script>
import { scrollHorizontally } from '../field-view'

export default {
  props: {
    values: { type: Array, required: true },
    description: { type: String, default: '' },
  },
  methods: { scrollValues: scrollHorizontally },
}
</script>

<style>
.dictionary-enum-values {
  display: flex;
  align-items: center;
  max-width: 100%;
  column-gap: 12px;
  overflow-x: auto;
  white-space: nowrap;
  scrollbar-width: thin;
}
.dictionary-enum-entry { flex: 0 0 auto; color: #36851f; }
.dictionary-field-description { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
</style>
