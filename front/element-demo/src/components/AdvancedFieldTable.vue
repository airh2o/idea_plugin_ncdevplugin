<template>
  <section class="advanced-field-table" aria-label="增强字段表格">
    <div class="advanced-table-tools">
      <el-select v-model="activeColumn" size="mini" placeholder="选择筛选列" aria-label="选择筛选列">
        <el-option v-for="column in activeColumns" :key="column.key" :label="column.label" :value="column.key"/>
      </el-select>
      <el-input v-if="activeColumn" v-model="columnQuery" size="mini" clearable prefix-icon="el-icon-search"
                placeholder="输入此列的关键词" aria-label="列筛选内容"/>
      <div class="advanced-filter-tags">
        <el-tag v-for="column in inactiveFilters" :key="column.key" size="small" closable
                @close="clearFilter(column.key)">{{ column.label }} · {{ queries[column.key] }}</el-tag>
      </div>
      <el-button v-if="hasFilters" size="mini" type="text" @click="queries = {}">清空列筛选</el-button>
      <el-popover placement="bottom-end" trigger="click" width="240">
        <div v-for="(column, index) in activeColumns" :key="column.key" class="advanced-column-order">
          <span>{{ column.label }}</span>
          <el-button type="text" size="mini" icon="el-icon-top" v-bind:aria-label="'上移' + column.label"
                     :disabled="index === 0" @click="moveColumn(index, -1)"/>
          <el-button type="text" size="mini" icon="el-icon-bottom" v-bind:aria-label="'下移' + column.label"
                     :disabled="index === activeColumns.length - 1" @click="moveColumn(index, 1)"/>
        </div>
        <el-button slot="reference" size="mini" icon="el-icon-s-operation">列顺序</el-button>
      </el-popover>
    </div>
    <el-table ref="grid" :key="order.join('|')" :data="rootRows" :height="height" :row-class-name="rowClassName"
              @expand-change="onReferenceExpanded" @sort-change="queuePinLayout"
              row-key="treeKey" :tree-props="{ hasChildren: 'hasReferenceFields' }" :load="loadReferenceFields" lazy
              size="small" stripe border highlight-current-row empty-text="没有符合筛选条件的字段">
      <el-table-column type="index" fixed="left" width="48" align="center"/>
      <el-table-column v-for="(column, index) in activeColumns" :key="column.key" :prop="column.key"
                       :label="column.label" :min-width="widths[column.key] || column.width" :fixed="index === 0 ? 'left' : false"
                       sortable :show-overflow-tooltip="column.key !== 'description'">
        <template slot-scope="{ row }">
          <span v-if="index === 0 && row.hasReferenceFields" :data-reference-parent="row.treeKey" hidden/>
          <div v-if="row.page" class="reference-page">
            <template v-if="index === 0">
              <el-button v-if="row.page.number > 0" type="text" size="mini"
                         @click.stop="showReferencePage(row.page, -1)">上一批</el-button>
              <el-button v-if="row.page.number + 1 < row.page.count" type="text" size="mini"
                         @click.stop="showReferencePage(row.page, 1)">下一批</el-button>
              <span :title="'共 ' + row.page.parent.targetFields.length + ' 个引用字段'">{{ row.page.number + 1 }} / {{ row.page.count }}</span>
            </template>
          </div>
          <dictionary-field-description v-else-if="column.key === 'description'"
                                        :values="enumValues(row)" :description="String(row.description || '')"/>
          <el-button v-else-if="column.key === 'refModelDesc' && isEntityReference(row)"
                     type="text" size="mini" class="advanced-field-action" @click="$emit('open-reference', row.fieldSource)">
            {{ cellText(row, column.key) || row.dataType }}
          </el-button>
          <span v-else-if="column.key === 'refModelDesc'" class="advanced-field-type">{{ cellText(row, column.key) }}</span>
          <span v-else-if="column.key === 'fileTypeDesc' && row.fileTypeDesc"
                class="advanced-field-type">{{ row.fileTypeDesc }}</span>
          <span v-else>{{ cellText(row, column.key) }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" fixed="right" width="86" align="center">
        <template slot-scope="{ row }">
          <el-button v-if="!row.page" type="text" size="mini" @click="$emit('copy-field', row.fieldName || row.name)">复制字段</el-button>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>

<script>
import { FIELD_COLUMNS } from '../field-view'
import { searchQuery } from '../search-query'
import DictionaryFieldDescription from './DictionaryFieldDescription.vue'

const REFERENCE_PAGE_SIZE = 32

const columnsByKey = FIELD_COLUMNS.reduce((columns, [key, label]) => {
  columns[key] = { key, label, width: key === 'nullable' ? 92 : key === 'description' ? 240 : 148 }
  return columns
}, {})

export default {
  components: { DictionaryFieldDescription },
  props: {
    rows: { type: Array, required: true },
    columns: { type: Object, required: true },
    widths: { type: Object, default: () => ({}) },
    rootId: { type: String, required: true },
    height: Number,
    hasReference: { type: Function, required: true },
    referenceLabel: { type: Function, required: true },
    enumValues: { type: Function, required: true },
  },
  data() {
    return { order: FIELD_COLUMNS.map(([key]) => key), activeColumn: '', queries: {} }
  },
  computed: {
    activeColumns() {
      return this.order.filter(key => this.columns[key]).map(key => columnsByKey[key])
    },
    columnQuery: {
      get() { return this.queries[this.activeColumn] || '' },
      set(value) { this.$set(this.queries, this.activeColumn, value) },
    },
    inactiveFilters() {
      return this.activeColumns.filter(({ key }) => key !== this.activeColumn && (this.queries[key] || '').trim())
    },
    hasFilters() {
      return this.activeColumns.some(({ key }) => (this.queries[key] || '').trim())
    },
    // 保留多个列条件并与外层搜索叠加，筛选的是表格上可见的值。
    // Combine column filters with the outer search and use the same display values as the cells.
    filteredRows() {
      const filters = this.activeColumns.map(({ key }) => [key, searchQuery(this.queries[key])])
        .filter(([, query]) => !query.empty)
      if (!filters.length) return this.rows
      return this.rows.map(row => {
        const scores = filters.map(([key, query]) => query.score([this.cellText(row, key)]))
        return { row, score: scores.includes(-1) ? -1 : scores.reduce((total, value) => total + value, 0) }
      }).filter(item => item.score >= 0).sort((a, b) => b.score - a.score).map(item => item.row)
    },
    rootRows() {
      return this.fieldNodes(this.filteredRows, '', [this.rootId])
    },
  },
  watch: {
    activeColumns: {
      immediate: true,
      handler(columns) {
        if (!columns.some(({ key }) => key === this.activeColumn)) this.activeColumn = columns.length ? columns[0].key : ''
      },
    },
    filteredRows: {
      immediate: true,
      handler(rows) { this.$emit('row-count', rows.length) },
    },
  },
  mounted() { this.bindReferencePin() },
  updated() { this.bindReferencePin() },
  beforeDestroy() { this.unbindReferencePin() },
  methods: {
    bindReferencePin() {
      const grid = this.$refs.grid
      const body = this.height && grid && grid.bodyWrapper
      if (body !== this.pinBody) {
        this.unbindReferencePin()
        if (!body) return
        this.pinBody = body
        body.addEventListener('scroll', this.queuePinScroll, { passive: true })
        if (typeof ResizeObserver !== 'undefined') {
          this.pinObserver = new ResizeObserver(this.queuePinLayout)
          this.pinObserver.observe(body)
          this.pinObserver.observe(body.querySelector('table'))
        }
      }
      if (body) this.queuePinLayout()
    },
    unbindReferencePin() {
      if (this.pinBody) this.pinBody.removeEventListener('scroll', this.queuePinScroll)
      if (this.pinObserver) this.pinObserver.disconnect()
      if (this.pinFrame) cancelAnimationFrame(this.pinFrame)
      this.setPinnedRows([], 0)
      this.pinBody = this.pinObserver = this.pinFrame = null
      this.pinBranches = []
    },
    queuePinLayout() {
      this.pinNeedsLayout = true
      this.queuePinScroll()
    },
    queuePinScroll() {
      if (!this.pinBody || this.pinFrame) return
      this.pinFrame = requestAnimationFrame(() => {
        this.pinFrame = null
        if (this.pinNeedsLayout) {
          this.pinNeedsLayout = false
          this.measureBranches()
        }
        this.pinAtScroll()
      })
    },
    measureBranches() {
      const stacks = []
      this.pinBranches = []
      const body = this.pinBody.querySelector('tbody')
      if (!body) return
      const rows = Array.from(body.rows)
      const origin = rows.length ? rows[0].offsetTop : 0
      // 记录每个展开分支的滚动范围。跨过分支末尾时，父行让位给下一组。
      // Measure each expanded branch; its parent yields as the next group reaches the top.
      rows.forEach((row, index) => {
        if (!row.offsetHeight) return
        const level = row.classList.contains('advanced-reference-field')
          ? Number((row.className.match(/el-table__row--level-(\d+)/) || [0, 1])[1]) : 0
        const top = row.offsetTop - origin
        while (stacks.length && stacks[stacks.length - 1].level >= level) stacks.pop().end = top
        if (!row.querySelector('.el-table__expand-icon--expanded')) return
        const branch = { index, level, top, height: row.offsetHeight, end: this.pinBody.scrollHeight }
        stacks.push(branch)
        this.pinBranches.push(branch)
      })
    },
    pinAtScroll() {
      const scroll = this.pinBody.scrollTop
      let active
      for (const branch of this.pinBranches) {
        if (branch.top < scroll && scroll < branch.end && branch.end > branch.top + branch.height) active = branch
      }
      const offset = active && Math.min(scroll, active.end - active.height) - active.top
      if (!offset) {
        this.setPinnedRows([], 0)
        return
      }
      // 移动 Element 的原行和固定列副本，列宽、横向滚动与折叠按钮保持对齐。
      // Move the real row and fixed-column copies so widths, horizontal scroll, and controls remain aligned.
      const grids = this.$refs.grid.$el.querySelectorAll('.el-table__body-wrapper tbody, .el-table__fixed-body-wrapper tbody')
      const rows = Array.from(grids, body => body.rows[active.index]).filter(Boolean)
      this.setPinnedRows(rows, offset)
    },
    setPinnedRows(rows, offset) {
      for (const row of this.pinnedRows || []) {
        if (rows.includes(row)) continue
        row.classList.remove('reference-parent-pinned')
        row.style.removeProperty('--reference-pin-offset')
      }
      for (const row of rows) {
        row.classList.add('reference-parent-pinned')
        row.style.setProperty('--reference-pin-offset', offset + 'px')
      }
      this.pinnedRows = rows
    },
    // 按引用路径延迟读取子实体字段，路径键区分同一实体的多次引用并截断循环引用。
    // Resolve child fields lazily. Path-based row keys distinguish repeated references and terminate cycles.
    fieldNodes(fields, parentKey, ancestors) {
      const occurrences = new Map()
      return fields.map(field => {
        const id = JSON.stringify([field.id || '', field.name || '', field.fieldName || ''])
        const count = occurrences.get(id) || 0
        occurrences.set(id, count + 1)
        const target = this.hasReference(field.dataType)
        const isEntity = target && (target.classType == null || Number(target.classType) === 201)
        const targetId = target && String(target.id || field.dataType)
        const targetFields = isEntity && Array.isArray(target.perperties) && !ancestors.includes(targetId)
          ? target.perperties : null
        return {
          ...field,
          treeKey: parentKey + '/' + id + '/' + count,
          fieldSource: field,
          ancestors,
          targetId,
          targetFields,
          hasReferenceFields: !!(targetFields && targetFields.length),
        }
      })
    },
    loadReferenceFields(row, treeNode, resolve) {
      resolve(this.referencePage(row, 0))
    },
    referencePage(parent, number) {
      const fields = parent.targetFields || []
      const start = number * REFERENCE_PAGE_SIZE
      const count = Math.ceil(fields.length / REFERENCE_PAGE_SIZE)
      const children = this.fieldNodes(fields.slice(start, start + REFERENCE_PAGE_SIZE),
        parent.treeKey + '/batch-' + number, [...parent.ancestors, parent.targetId])
      if (count > 1) children.push({
        treeKey: parent.treeKey + '/pager',
        page: { parent, number, count },
        ancestors: [...parent.ancestors, parent.targetId],
      })
      return children
    },
    // Element 会保留已折叠的隐藏 DOM，清空懒加载分支让隐藏子行真正卸载。
    // Element retains collapsed rows in the DOM. Drop the lazy branch so hidden rows are unmounted.
    dropChildren(state, key) {
      const children = state.lazyTreeNodeMap[key]
      if (!children) return
      for (const child of children) this.dropChildren(state, child.treeKey)
      if (state.treeData[key]) {
        state.treeData[key].loaded = false
        state.treeData[key].expanded = false
      }
      this.$delete(state.lazyTreeNodeMap, key)
    },
    onReferenceExpanded(row, expanded) {
      console.log('[NC_DICT][高级表格] 展开/收起引用字段', { fieldName: row && row.fieldName, expanded, 子字段数: row && row.targetFields ? row.targetFields.length : 0 })
      if (!expanded) this.dropChildren(this.$refs.grid.store.states, row.treeKey)
      this.queuePinLayout()
    },
    showReferencePage(page, change) {
      console.log('[NC_DICT][高级表格] 引用字段翻页', change)
      const state = this.$refs.grid.store.states
      const key = page.parent.treeKey
      for (const child of state.lazyTreeNodeMap[key] || []) this.dropChildren(state, child.treeKey)
      this.$set(state.lazyTreeNodeMap, key, this.referencePage(page.parent, page.number + change))
      this.$nextTick(() => {
        const body = this.$refs.grid && this.$refs.grid.bodyWrapper
        if (!body) return
        const marker = Array.from(body.querySelectorAll('[data-reference-parent]'))
          .find(item => item.dataset.referenceParent === key)
        if (marker) {
          // 从父行开始查看新一批，避免翻页后停在批次末尾。
          // Start the newly selected batch at its parent instead of leaving the pager in view.
          const parent = marker.closest('tr')
          if (this.pinBody) body.scrollTop = parent.offsetTop
          else parent.scrollIntoView({ block: 'nearest' })
        }
        this.queuePinLayout()
      })
    },
    // 只有真实实体（classType 201 且有物理表）才是可跳转的蓝色引用，基础类型只显示名称。
    // hasReference prop is the classById function: it returns a class object, not a boolean.
    isEntityReference(row) {
      const target = this.hasReference(row && row.dataType)
      return !!(target && target.defaultTableName &&
        (target.classType == null || Number(target.classType) === 201))
    },
    cellText(row, key) {
      if (key === 'refModelDesc') return String(this.referenceLabel(row) || '')
      if (key === 'nullable' && (row.nullable === true || row.nullable === false)) return row.nullable ? '可空' : '必填'
      if (key === 'description') {
        const values = this.enumValues(row)
        if (values.length) return values.map(entry => entry.value + '=' + entry.name).join(' ')
      }
      return row[key] == null ? '' : String(row[key])
    },
    rowClassName({ row }) {
      return [row.isKey ? 'table-row-pk' : '', row.ancestors.length > 1 ? 'advanced-reference-field' : '',
        row.page ? 'advanced-reference-page' : ''].join(' ')
    },
    clearFilter(key) {
      console.log('[NC_DICT][高级表格] 清除列筛选', key)
      this.$delete(this.queries, key)
    },
    moveColumn(index, offset) {
      console.log('[NC_DICT][高级表格] 调整列顺序', { index, offset })
      const from = this.order.indexOf(this.activeColumns[index].key)
      const to = this.order.indexOf(this.activeColumns[index + offset].key)
      const order = this.order.slice()
      const key = order[from]
      order[from] = order[to]
      order[to] = key
      this.order = order
      this.$nextTick(() => this.$refs.grid.doLayout())
    },
    // 复制和导出使用 Element 的实际排序结果，保留列筛选条件。
    // Copy and export the grid's sorted rows with every active column filter applied.
    rowsForExport() {
      return this.$refs.grid ? this.$refs.grid.store.states.data.map(row => row.fieldSource) : this.filteredRows
    },
  },
}
</script>

<style>
.advanced-field-table { background: #fff; }
.advanced-table-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  padding: 8px 10px;
  border-bottom: 1px solid var(--dictionary-border);
  background: #f6fafb;
}
.advanced-table-tools > .el-select { width: 128px; }
.advanced-table-tools > .el-input { flex: 1 1 145px; max-width: 270px; }
.advanced-filter-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.advanced-column-order { display: flex; gap: 8px; align-items: center; min-height: 28px; }
.advanced-column-order > span { flex: 1; }
.advanced-column-order .el-button { padding: 3px; }
.advanced-field-table .el-table th { background: #edf4f6; color: #304a55; }
.advanced-field-table .el-table--small td { padding: 5px 0; }
.advanced-field-table .el-table .el-button--text { padding: 2px 0; }
.advanced-field-action { white-space: nowrap; }
.advanced-field-table .el-table__expand-icon { color: #176c76; }
.advanced-field-table .el-table__row.reference-parent-pinned {
  position: relative;
  transform: translateY(var(--reference-pin-offset));
  z-index: 2;
}
.advanced-field-table .reference-parent-pinned > td {
  box-shadow: 0 1px #bfd3e0;
}
.reference-page { display: flex; align-items: center; gap: 5px; white-space: nowrap; color: #315869; }
.reference-page .el-button + .el-button { margin-left: 0; }
.advanced-field-type {
  display: inline-block;
  padding: 0 6px;
  border-radius: 4px;
  background: #ebf5f4;
  color: #285c61;
  font-family: Consolas, monospace;
}
</style>
