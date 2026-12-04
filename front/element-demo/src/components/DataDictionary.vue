<template>
  <div class="top">
    <el-container>
      <el-container>
        <el-aside class="left-div-aside" :style="{ width: sidebarWidth + 'px' }" v-show="showLeftTree">
          <div class="sidebar-title">对象浏览</div>
          <el-drawer
              title="数据字典显示设置"
              append-to-body
              :visible.sync="showSettingPanel"
              :direction="'ltr'"
              class="left-div-aside-setting"
          >
            <el-tag>树显示字段:</el-tag>
            <el-select
                class="left-treeShowNames"
                v-model="treeShowNames"
                clearable
                filterable
                multiple
                placeholder="树显示字段"
            >
              <el-option
                  v-for="item in treeShowNamesOptions"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
              >
              </el-option>
            </el-select>

            <el-tag>搜索哪些地方:</el-tag>
            <el-select
                class="left-searchPlaces"
                v-model="treeSearchPlaces"
                clearable
                filterable
                multiple
                placeholder="搜索哪些地方"
            >
              <el-option
                  v-for="item in treeSearchPlacesOptions"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
              >
              </el-option>
            </el-select>

            <el-tag>搜索大小写是否敏感:</el-tag>
            <el-switch
                class="left-searchIncloudProperts"
                v-model="searchAutoLower"
                active-text="不敏感"
                inactive-text="敏感"
            >
            </el-switch>

            <div>
              <el-tag>类名是否显示全名称:</el-tag>
              <el-switch
                  class="left-showSimpleClassName"
                  v-model="showSimpleClassName"
                  active-text="简单名称"
                  inactive-text="包+类名"
              >
              </el-switch>
            </div>

            <div>
              <el-tag>Tab标签只显示名称:</el-tag>
              <el-switch
                  class="left-showSimpleClassName"
                  v-model="tabTitleJustShowDisplayname"
                  active-text="名称"
                  inactive-text="名称+编码+表名称"
              >
              </el-switch>
            </div>

            <div>
              <el-checkbox v-model="notShowCalculation">不显示计算属性</el-checkbox>
            </div>
            <div>
              <el-checkbox v-model="notShowDynamic">不显示动态属性</el-checkbox>
            </div>

            <div>
              <el-tag>表格显示哪些列:</el-tag>
              <br>
              <el-checkbox v-model="tableShowColumns.name">属性编码</el-checkbox>
              <el-checkbox v-model="tableShowColumns.displayName">属性名称</el-checkbox>
              <el-checkbox v-model="tableShowColumns.fieldName">字段编码</el-checkbox>
              <el-checkbox v-model="tableShowColumns.fileTypeDesc">字段类型</el-checkbox>
              <el-checkbox v-model="tableShowColumns.nullable">可空</el-checkbox>
              <el-checkbox v-model="tableShowColumns.refModelDesc">引用模型</el-checkbox>
              <el-checkbox v-model="tableShowColumns.defaultValue">默认值</el-checkbox>
              <el-checkbox v-model="tableShowColumns.description">取值范围/枚举</el-checkbox>
            </div>

            <div>
              <el-tag>其他设置:</el-tag>
              <br>
              <el-switch active-text="不显示自定义项"
                         inactive-text="显示"
                         v-model="hideDefFields">
              </el-switch>
              <el-switch active-text="不显示引用模型字段"
                         inactive-text="显示"
                         v-model="hideRefFields">
              </el-switch>
              <el-switch active-text="只显示自定义项"
                         inactive-text="全部"
                         v-model="onleyShowDefFields">
              </el-switch>
            </div>
          </el-drawer>

          <el-input
              class="left-filterText"
              clearable
              resize="both"
              v-model="filterText"
              ref="globalSearch"
              placeholder="搜索实体、表名或类名"
              size="small"
              suffix-icon="el-icon-search"
          />
          <el-tree
              :default-expanded-keys="rankedTree.expanded"
              :default-checked-keys="treeDefaultExpandedKeys"
              class="filter-tree"
              node-key="id"
              :data="rankedTree.nodes"
              :props="defaultProps"
              ref="tree"
              :highlight-current="true"
              @node-click="handleTreeNodeClick"
              empty-text="没有符合条件的对象"
          >
          </el-tree>


          <div class="resize-handle" role="separator" aria-label="调整浏览区宽度" tabindex="0"
               @mousedown.prevent="startResize" @keydown.left.prevent="resizeSidebar(-20)"
               @keydown.right.prevent="resizeSidebar(20)"></div>
        </el-aside>

        <el-container class="main-div" direction="vertical">
          <el-main ref="dictionaryMain" class="main-button-backs-div">
            <nav class="navigation-toolbar" aria-label="对象导航">
              <el-button-group>
                <el-button size="mini" icon="el-icon-arrow-left" :disabled="historyClassIdsIndex < 1" @click="gotoBack">后退</el-button>
                <el-button size="mini" :disabled="historyClassIdsIndex >= historyClassIds.length - 1" @click="gotoForward">前进<i class="el-icon-arrow-right el-icon--right"></i></el-button>
              </el-button-group>
              <el-button size="mini" :disabled="!showTabsValue" @click="expandByOpenTabs">在树中定位</el-button>
              <el-dropdown trigger="click" @command="openSavedObject">
                <el-button size="mini" icon="el-icon-star-off">收藏与最近打开<i class="el-icon-arrow-down el-icon--right"></i></el-button>
                <el-dropdown-menu slot="dropdown">
                  <el-dropdown-item v-if="!savedObjects.length" disabled>暂无记录</el-dropdown-item>
                  <el-dropdown-item v-for="object in savedObjects" :key="object.id" :command="object.id">
                    {{ object.favorite ? '★ ' : '' }}{{ object.label }}
                  </el-dropdown-item>
                </el-dropdown-menu>
              </el-dropdown>
              <el-button size="mini" :disabled="!tabsList.length" @click="closeAllTab">关闭全部</el-button>
              <!-- 将目录和显示设置并入导航工具栏，为对象与字段腾出纵向空间。
                   Keep sidebar and display controls with navigation to leave more room for entity fields. -->
              <el-radio-group v-model="showLeftTree" size="mini" aria-label="左侧导航显示方式">
                <el-radio-button :label="true">固定左侧</el-radio-button>
                <el-radio-button :label="false">隐藏目录</el-radio-button>
              </el-radio-group>
              <el-button size="mini" icon="el-icon-setting" @click="showSettingPanel = !showSettingPanel">显示设置</el-button>
            </nav>
            <div v-if="!tabsList.length" class="dictionary-empty">
              <i class="el-icon-collection"></i>
              <h2>{{ totalClassVONum ? '选择一个对象查看字段' : '当前数据字典没有可浏览的对象' }}</h2>
              <p v-if="totalClassVONum">可以从左侧目录进入，也可以用表名、类名或单据编码搜索。</p>
            </div>

            <el-tabs ref="objectTabs"
                class="main-tabs"
                :class="{ 'pin-object-header': pinObjectHeader }"
                v-model="showTabsValue"
                type="card"
                closable
                v-show="tabsList.length"
                @edit="handleTabsEdit"
                @tab-click="tabSelected"
            >
              <el-tab-pane
                  :key="item.name"
                  v-for="(item, index) in tabsList"
                  :label="item.title"
                  :name="item.name"
                  lazy
              >
                <!-- 实体信息和操作栏一起固定，滚动字段时仍可查看和操作当前实体。
                     Pin the entity summary and controls together so they stay usable while scrolling fields. -->
                <div class="object-header" :ref="'objectHeader-' + item.name">
                  <div class="main-title-div">
                  <el-link
                      v-if="item.nowClass && item.nowClass.displayName"
                      link
                      type="primary"
                  >
                    {{ buildTableClassTypeName(item) }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.displayName"
                      type="success"
                  >{{ `| 表: ${item.nowClass.defaultTableName}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.displayName"
                      link
                      type="info"
                  >{{ `| VO类: ${item.nowClass.fullClassName}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.aggFullClassName"
                      link
                      type="info"
                  >{{ `| Agg类: ${item.nowClass.aggFullClassName}` }}
                  </el-link>

                  <el-link
                      v-if="item.nowClass && item.nowClass.pk_billtypecode"
                      link
                      type="danger"
                  >{{ `| 单据编码: ${item.nowClass.pk_billtypecode}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.billtypename"
                      link
                      type="danger"
                  >{{ `| 单据名称: ${item.nowClass.billtypename}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.nodecode"
                      link
                      type="info"
                  >{{ `| 节点编码: ${item.nowClass.nodecode}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.fun_name"
                      link
                      type="info"
                  >{{ `| 重量端节点名: ${item.nowClass.fun_name}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.paramvalue"
                      link
                      type="info"
                  >{{ `| 重量端XML配置: ${item.nowClass.paramvalue}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.pagecode"
                      link
                      type="info"
                  >{{ `| 轻量端页码编码: ${item.nowClass.pagecode}` }}
                  </el-link>
                  <el-link
                      v-if="item.nowClass && item.nowClass.pageurl"
                      link
                      type="info"
                  >{{ `| 轻量端页码地址: ${item.nowClass.pageurl}` }}
                  </el-link>
                  <br/>

                  <div
                      v-if="item.nowCompoment && item.nowCompoment.classDTOS"
                      class="goto-button-div"
                      tabindex="0"
                      aria-label="横向滚动查看关联实体"
                      @wheel="scrollRelated"
                  >
                    <el-button
                        class="goto-button"
                        link
                        size="mini"
                        type="danger"
                        v-for="cc in item.nowCompoment.classDTOS"
                        :key="cc.id"
                        v-on:click="gotoClass(cc, 2)"
                    >
                      {{
                        cc.name +
                        " " +
                        cc.displayName +
                        " " +
                        (showSimpleClassName
                            ? (cc.fullClassName || "").split(".").pop()
                            : cc.fullClassName)
                      }}
                    </el-button>
                  </div>
                </div>

                  <div class="field-toolbar">
                  <el-input v-model="item.fieldQuery" clearable size="small" prefix-icon="el-icon-search"
                            placeholder="筛选字段名称、编码、类型或说明" aria-label="筛选字段"></el-input>
                  <el-checkbox v-model="item.keysOnly">仅主键</el-checkbox>
                  <el-checkbox v-model="pinObjectHeader" title="固定实体信息、表头和当前展开引用的父行">固定顶部</el-checkbox>
                  <span class="field-count">{{ fieldCount(item) }} / {{ item.tableData.length }} 个字段</span>
                  <el-button size="mini" icon="el-icon-s-grid" @click="switchFieldView(item)">
                    {{ advancedFieldView ? '切换为 Element 表格' : '切换为增强表格' }}
                  </el-button>
                  <el-button size="mini" :icon="favorites.includes(item.name) ? 'el-icon-star-on' : 'el-icon-star-off'"
                             @click="toggleFavorite(item.name)">{{ favorites.includes(item.name) ? '已收藏' : '收藏' }}</el-button>
                  <el-button size="mini" :disabled="!item.nowClass.defaultTableName"
                             @click="copyText(item.nowClass.defaultTableName)">复制表名</el-button>
                  <el-button size="mini" :disabled="!item.nowClass.defaultTableName || !fieldCount(item)"
                             @click="copySelect(item)">复制 SELECT</el-button>
                  <el-button size="mini" :disabled="!fieldCount(item)"
                             @click="copyJsonExample(item)">复制 JSON 案例</el-button>
                  <el-button size="mini" :disabled="!fieldCount(item)"
                             @click="downloadFields(item)">导出当前字段 CSV</el-button>
                  <el-button size="mini" icon="el-icon-download" :disabled="!fieldCount(item)" :loading="item.exportingExcel"
                             @click="downloadExcel(item)">导出 Excel</el-button>
                  </div>
                </div>
                <div class="props-table-div">
                  <advanced-field-table
                      v-if="advancedFieldView && item.name === showTabsValue"
                      :ref="'advancedTable-' + item.name"
                      :rows="visibleFields(item)"
                      :root-id="item.name"
                      :columns="tableShowColumns"
                      :widths="fieldWidths(item)"
                      :height="fixedFieldHeight"
                      :has-reference="classById"
                      :reference-label="buildTableRefModelDescColumnValue"
                      :enum-values="enumValues"
                      @row-count="item.advancedRowCount = $event"
                      @copy-field="copyText"
                      @open-reference="gotoClass($event, 1)"
                  />
                  <el-table
                      v-show="!advancedFieldView"
                      class="props-table"
                      border
                      stripe
                      :height="fixedFieldHeight"
                      :ref="'fieldTable-' + item.name"
                      empty-text="没有符合筛选条件的字段"
                      :highlight-current-row="true"
                      :data="visibleFields(item)"
                      :row-class-name="tableRowClassName"
                      style="width: 100%"
                  >
                    <el-table-column type="index"/>
                    <el-table-column
                        prop="name"
                        v-if="tableShowColumns.name"
                        label="属性编码"
                        sortable
                        :min-width="fieldWidths(item).name"
                        column-key="name"
                        :filters="filterOptions(item, 'name')"
                        :filter-method="nameFilterMethod"
                        :show-overflow-tooltip="true"
                    />
                    <el-table-column
                        prop="displayName"
                        label="属性名称" v-if="tableShowColumns.displayName"
                        sortable
                        :filters="filterOptions(item, 'displayName')"
                        :filter-method="displayNameFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).displayName"
                    />
                    <el-table-column
                        prop="fieldName"
                        label="字段编码" v-if="tableShowColumns.fieldName"
                        sortable
                        :filters="filterOptions(item, 'fieldName')"
                        :filter-method="fieldNameFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).fieldName"
                    />
                    <el-table-column
                        prop="fileTypeDesc"
                        label="字段类型" v-if="tableShowColumns.fileTypeDesc"
                        sortable
                        :filters="filterOptions(item, 'fileTypeDesc')"
                        :filter-method="fileTypeDescFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).fileTypeDesc"
                    />
                    <el-table-column
                        prop="nullable" v-if="tableShowColumns.nullable"
                        label="可空"
                        sortable
                        :filters="filterOptions(item, 'nullable')"
                        :filter-method="nullableFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).nullable"
                    />
                    <el-table-column
                        prop="refModelDesc" v-if="tableShowColumns.refModelDesc"
                        label="引用模型"
                        sortable
                        :filters="filterOptions(item, 'refModelDesc')"
                        :filter-method="refModelDescFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).refModelDesc"
                    >
                      <template slot-scope="scope">
                        <el-link
                            link
                            :type="isEntityReference(scope.row) ? 'primary' : 'info'"
                            :disabled="!isEntityReference(scope.row)"
                            v-on:click="gotoClass(scope.row, 1)"
                        >
                          {{
                            buildTableRefModelDescColumnValue(scope.row)
                          }}
                          <i class="el-icon-view el-icon--right"></i>
                        </el-link>
                      </template>
                    </el-table-column>
                    <el-table-column
                        prop="defaultValue"
                        label="默认值" v-if="tableShowColumns.defaultValue"
                        sortable
                        :filters="filterOptions(item, 'defaultValue')"
                        :filter-method="defaultValueFilterMethod"
                        :show-overflow-tooltip="true"
                        :min-width="fieldWidths(item).defaultValue"
                    />
                    <el-table-column
                        prop="description" v-if="tableShowColumns.description"
                        label="取值范围/枚举"
                        sortable
                        :filters="filterOptions(item, 'description')"
                        :filter-method="descriptionFilterMethod"
                        :min-width="fieldWidths(item).description"
                    >
                      <template slot-scope="scope">
                        <dictionary-field-description :values="enumValues(scope.row)" :description="String(scope.row.description || '')"/>
                      </template>
                    </el-table-column>
                    <el-table-column label="操作" width="88" fixed="right">
                      <template slot-scope="scope">
                        <el-button type="text" size="mini" @click="copyText(scope.row.fieldName || scope.row.name)">复制字段</el-button>
                      </template>
                    </el-table-column>
                  </el-table>
                </div>
              </el-tab-pane>
            </el-tabs>
          </el-main>

          <!-- 保留原来的作者联系方式、字典信息和实体数，窄屏时允许折行。
               Keep the original author, dictionary and entity-count text, and allow wrapping on narrow screens. -->
          <el-footer height="auto" class="footer-info">
            <el-tag size="small">{{
              `数据字典作者: QQ:209308043, 微信:yongyourj, 欢迎私活联系! 版本: ${(agg && agg.ncVersion) || ""}, Group: ${(agg && agg.groupName) || ""}, 项目: ${(agg && agg.projectName) || ""} 左侧树按住左键拖动可以调整宽度哦 `
            }}</el-tag>
            <el-tag size="small" type="danger">总计实体数: {{ totalClassVONum }}</el-tag>
          </el-footer>
        </el-container>
      </el-container>
    </el-container>
  </div>
</template>

<script>
import AdvancedFieldTable from './AdvancedFieldTable.vue'
import DictionaryFieldDescription from './DictionaryFieldDescription.vue'
import { columnOptions, enumValuesForField, fieldColumnWidths, fieldsCsv, fieldsJsonExample, fieldsSelect, filterFields, scrollHorizontally } from '../field-view'
import { fieldsExcel } from '../field-excel'
import { searchQuery } from '../search-query'

export default {
  name: "DataDictionary",
  components: { AdvancedFieldTable, DictionaryFieldDescription },
  props: {
    msg: String,
  },
  computed: {
    rankedTree() {
      const query = searchQuery(this.filterText, this.searchAutoLower)
      if (query.empty) return { nodes: this.treeData, expanded: this.treeDefaultExpandedKeys }
      const expanded = new Set(this.treeDefaultExpandedKeys)
      // 目录显示后代最高分，并保持原模块层级。 Rank folders by their best descendant without flattening the directory.
      const rank = nodes => nodes.map(node => {
        const children = rank(node.childs || [])
        const score = Math.max(this.treeNodeScore(query, node), children.length ? children[0].score : -1)
        if (children.length) expanded.add(node.id)
        return { node: { ...node, childs: children.map(child => child.node) }, score }
      }).filter(entry => entry.score >= 0).sort((a, b) => b.score - a.score)
      return { nodes: rank(this.treeData).map(entry => entry.node), expanded: Array.from(expanded) }
    },
    fixedFieldHeight() {
      return this.pinObjectHeader ? this.fieldTableHeight : undefined
    },
    storageKey() {
      const data = this.agg
      return 'nc-dictionary:' + [data && data.projectName, data && data.groupName, data && data.ncVersion].join(':')
    },
    savedObjects() {
      const ids = [...new Set([...this.favorites, ...this.recentObjects])]
      return ids.map(id => {
        const object = this.classById(id)
        return object && { id, label: object.displayName || object.defaultTableName || object.name || id, favorite: this.favorites.includes(id) }
      }).filter(Boolean)
    },
  },
  watch: {
    favorites: "savePreferences",
    recentObjects: "savePreferences",
    sidebarWidth: "savePreferences",
    showLeftTree(val) {
      console.log('[NC_DICT] 显示方式切换: 左侧目录=', val)
      this.savePreferences()
    },
    showSettingPanel(val) {
      console.log('[NC_DICT] 显示设置面板切换=', val)
    },
    filterText(val) {
      console.log('[NC_DICT] 搜索框输入=', val)
    },
    showTabsValue(val) {
      console.log('[NC_DICT] 当前页签切换为=', val)
      this.observeFieldViewport()
    },
    pinObjectHeader(val) {
      console.log('[NC_DICT] 固定对象标题切换=', val)
      this.savePreferences()
      this.observeFieldViewport()
    },
    advancedFieldView(val) {
      console.log('[NC_DICT] 增强字段视图切换=', val)
      this.savePreferences()
      this.observeFieldViewport()
    },
    tableShowColumns: { deep: true, handler: "savePreferences" },
  },
  methods: {
    classById(id) {
      return this.agg && this.agg.classMap && this.agg.classMap[id]
    },
    // 两种表格复用字段搜索和全局过滤条件，切换展示方式时无需重输查询。
    // Share search and global field filters so switching table views does not require re-entering the query.
    visibleFields(item) {
      return filterFields(item.tableData, item.fieldQuery, {
        keysOnly: item.keysOnly, hideCalculation: this.notShowCalculation, hideDynamic: this.notShowDynamic,
        hideCustom: this.hideDefFields, onlyCustom: this.onleyShowDefFields, hideReferences: this.hideRefFields,
      })
    },
    filterOptions(item, key) {
      return item.columnFilters[key]
    },
    fieldWidths(item) {
      // 同一实体的两种字段表格共用列宽样本。 Reuse the same width sample in both views of an entity.
      if (!this.fieldWidthCache) this.fieldWidthCache = new WeakMap()
      const fields = item.tableData
      if (!this.fieldWidthCache.has(fields)) {
        this.fieldWidthCache.set(fields, fieldColumnWidths(fields, this.buildTableRefModelDescColumnValue))
      }
      return this.fieldWidthCache.get(fields)
    },
    resizeSidebar(delta) {
      this.sidebarWidth = Math.max(220, Math.min(600, this.sidebarWidth + delta))
    },
    startResize(event) {
      this.stopResize()
      let previous = event.clientX
      this.moveSidebar = move => {
        this.resizeSidebar(move.clientX - previous)
        previous = move.clientX
      }
      window.addEventListener('mousemove', this.moveSidebar)
      window.addEventListener('mouseup', this.stopResize)
    },
    stopResize() {
      if (this.moveSidebar) window.removeEventListener('mousemove', this.moveSidebar)
      window.removeEventListener('mouseup', this.stopResize)
      this.moveSidebar = null
    },
    savePreferences() {
      try {
        localStorage.setItem(this.storageKey, JSON.stringify({
          favorites: this.favorites, recent: this.recentObjects, sidebarWidth: this.sidebarWidth,
          showLeftTree: this.showLeftTree, pinObjectHeader: this.pinObjectHeader, advancedFieldView: this.advancedFieldView,
          columns: this.tableShowColumns,
        }))
      } catch (error) {
        // The browser can disable storage for files opened from disk.
      }
    },
    toggleFavorite(id) {
      console.log('[NC_DICT] 点击收藏/取消收藏', id)
      this.favorites = this.favorites.includes(id) ? this.favorites.filter(value => value !== id) : [id, ...this.favorites]
    },
    openSavedObject(id) {
      console.log('[NC_DICT] 打开收藏对象', id)
      this.gotoClass({ id }, 2)
    },
    trackVisit(id) {
      console.log('[NC_DICT] 记录访问', id)
      if (this.historyClassIds[this.historyClassIdsIndex] !== id) {
        this.historyClassIds = [...this.historyClassIds.slice(0, this.historyClassIdsIndex + 1), id]
        this.historyClassIdsIndex = this.historyClassIds.length - 1
      }
      this.recentObjects = [id, ...this.recentObjects.filter(other => other !== id)].slice(0, 12)
    },
    tabSelected(tab) {
      console.log('[NC_DICT] 切换页签 tab', { name: tab && tab.name, label: tab && tab.label })
      this.trackVisit(tab.name)
    },
    // 优先用系统剪贴板 API，离线浏览器权限受限时走旧版复制方式。
    // Use the clipboard API first and fall back to legacy copy when offline browser permissions limit it.
    copyText(text) {
      console.log('[NC_DICT] 点击复制', text)
      if (!text) return
      const fallback = () => {
        const input = document.createElement('textarea')
        input.value = text
        input.style.position = 'fixed'
        input.style.opacity = '0'
        document.body.appendChild(input)
        input.select()
        let copied = false
        try { copied = document.execCommand('copy') } finally { input.remove() }
        if (copied) this.$message.success('已复制')
        else this.$message.warning('浏览器未允许复制，请手动选择文本')
      }
      if (navigator.clipboard) navigator.clipboard.writeText(text).then(() => this.$message.success('已复制'), fallback)
      else fallback()
    },
    tableReference(key) {
      const reference = this.$refs[key]
      return Array.isArray(reference) ? reference[0] : reference
    },
    switchFieldView(item) {
      console.log('[NC_DICT] 切换字段视图', { name: item && item.name, 切换后增强视图: !this.advancedFieldView })
      this.advancedFieldView = !this.advancedFieldView
      if (!this.advancedFieldView) {
        this.$nextTick(() => {
          const table = this.tableReference('fieldTable-' + item.name)
          if (table) table.doLayout()
        })
      }
    },
    observeFieldViewport() {
      this.$nextTick(() => {
        const elements = this.fieldViewportElements()
        if (this.fieldViewportObserver) {
          this.fieldViewportObserver.disconnect()
          if (this.pinObjectHeader) {
            Object.values(elements).filter(Boolean).forEach(element => this.fieldViewportObserver.observe(element))
          }
        }
        this.sizeFieldViewport()
      })
    },
    fieldViewportElements() {
      const tabs = this.$refs.objectTabs
      const advanced = this.tableReference('advancedTable-' + this.showTabsValue)
      return {
        main: this.$refs.dictionaryMain && this.$refs.dictionaryMain.$el,
        tabBar: tabs && tabs.$el.querySelector('.el-tabs__header'),
        summary: this.tableReference('objectHeader-' + this.showTabsValue),
        advancedTools: advanced && advanced.$el.querySelector('.advanced-table-tools'),
      }
    },
    sizeFieldViewport() {
      if (!this.pinObjectHeader) return
      // 按实际的顶部区域高度限制表格，使用表格自己的表体滚动保留表头、列操作和横向对齐。
      // Size the grid from the measured top area so its own body scroll keeps headers, controls, and columns aligned.
      const { main, tabBar, summary, advancedTools } = this.fieldViewportElements()
      if (!main || !summary || !tabBar) return
      const padding = window.getComputedStyle(main)
      const height = main.clientHeight - parseFloat(padding.paddingTop) - parseFloat(padding.paddingBottom)
        - tabBar.offsetHeight - summary.offsetHeight - (advancedTools ? advancedTools.offsetHeight : 0) - 2
      this.fieldTableHeight = Math.max(180, height)
    },
    fieldCount(item) {
      return this.advancedFieldView && item.advancedRowCount !== null
        ? item.advancedRowCount : this.visibleFields(item).length
    },
    currentTableRows(item) {
      // 复制和导出共用当前视图的筛选与排序。 Copy and export share the active view's filters and sort order.
      const advanced = this.tableReference('advancedTable-' + item.name)
      if (this.advancedFieldView && advanced) return advanced.rowsForExport()
      const table = this.tableReference('fieldTable-' + item.name)
      return table && table.store ? table.store.states.data : this.visibleFields(item)
    },
    copySelect(item) {
      console.log('[NC_DICT] 点击复制 SELECT', { name: item && item.name, table: item && item.nowClass && item.nowClass.defaultTableName })
      const sql = fieldsSelect(item.nowClass.defaultTableName, this.currentTableRows(item))
      console.log('[NC_DICT] SELECT 生成结果', { sqlLen: sql ? sql.length : 0 })
      if (sql) this.copyText(sql)
      else this.$message.info('当前筛选条件下没有数据库字段')
    },
    copyJsonExample(item) {
      console.log('[NC_DICT] 点击复制 JSON 案例', { name: item && item.name })
      const rows = this.currentTableRows(item)
      console.log('[NC_DICT] JSON 案例字段数=', rows.length)
      rows.slice(0, 3).forEach((r, idx) => console.log('[NC_DICT]   JSON字段' + idx + ' 枚举解析', r && r.fieldName, JSON.stringify(this.enumValues(r))))
      const json = fieldsJsonExample(rows, this.enumValues)
      console.log('[NC_DICT] JSON 案例生成结果', { jsonLen: json ? json.length : 0 })
      if (json) this.copyText(json)
      else this.$message.info('当前筛选条件下没有可复制的字段')
    },
    downloadFields(item) {
      console.log('[NC_DICT] 点击导出字段 CSV', { name: item && item.name })
      const rows = this.currentTableRows(item)
      if (rows.length) {
        this.saveFieldsFile(item, new Blob(['\uFEFF', fieldsCsv(rows)], { type: 'text/csv;charset=utf-8' }), 'csv')
      }
    },
    downloadExcel(item) {
      console.log('[NC_DICT] 点击导出 Excel', { name: item && item.name })
      const rows = this.currentTableRows(item)
      if (!rows.length) {
        this.$message.info('当前筛选条件下没有可导出的字段')
        return
      }
      item.exportingExcel = true
      try {
        const buffer = fieldsExcel(rows)
        const file = new Blob([buffer], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' })
        this.saveFieldsFile(item, file, 'xlsx')
      } catch (error) {
        this.$message.error('Excel 导出失败，请重试')
      } finally {
        item.exportingExcel = false
      }
    },
    saveFieldsFile(item, file, extension) {
      const url = URL.createObjectURL(file)
      const link = document.createElement('a')
      link.href = url
      const name = item.nowClass.defaultTableName || item.title || '字段'
      link.download = name.replace(/[\\/:*?"<>|]/g, '_') + '.' + extension
      link.click()
      setTimeout(() => URL.revokeObjectURL(url), 1000)
    },
    enumValues: enumValuesForField,
    treeNodeScore(query, node) {
      const entity = this.classById(node.id) || {}
      const fields = [
        node.displayname, node.name || entity.name, node.defaultTableName || entity.defaultTableName,
        node.fullClassName || entity.fullClassName, entity.pk_billtypecode, entity.billtypename, entity.nodecode,
        this.treeSearchPlaces.some(place => Number(place) === 8) && entity.perperties ? JSON.stringify(entity.perperties) : '',
        entity.fun_name, entity.paramvalue, entity.pagecode, entity.pageurl,
      ]
      // 拼音索引（导出时预生成）追加为独立匹配项，中文/全拼/首字母均可命中左侧树。
      const pinyin = [node.py, entity.py].filter(Boolean)
      return query.score([...this.treeSearchPlaces.map(place => fields[Number(place) - 1]), ...pinyin])
    },
    scrollRelated: scrollHorizontally,
    /**
     * 属性表格 点击了 跳转某个 关联class
     * @param row
     */
    gotoClass(row, type) {
      const id = type === 1 ? row.dataType : row.id
      console.log('[NC_DICT] 点击跳转类', { id, type, rowName: row && (row.displayName || row.name) })
      if (!this.classById(id)) {
        console.log('[NC_DICT] 跳转失败: 当前字典中找不到该类', id)
        this.$message.warning('此对象未包含在当前数据字典中')
        return
      }
      if (type !== 4 && type !== 5) this.trackVisit(id)
      if (!this.tabsList.some(tab => tab.name === id)) this.openEntity2Tab(id)
      this.showTabsValue = id
    },
    openEntity2Tab(id) {
      console.log('[NC_DICT] 打开实体页签', id)
      const entity = this.classById(id)
      const tableData = Array.isArray(entity.perperties) ? entity.perperties : []
      console.log('[NC_DICT] 实体字段数=', tableData.length, ' 其中枚举字段数=', tableData.filter(p => p && typeof p.description === 'string' && p.description.trim().startsWith('[')).length)
      const columns = ['name', 'displayName', 'fieldName', 'fileTypeDesc', 'nullable', 'refModelDesc', 'defaultValue', 'description']
      const columnFilters = {}
      columns.forEach(key => { columnFilters[key] = columnOptions(tableData, key) })
      this.tabsList.push({
        title: this.tabTitleJustShowDisplayname ? (entity.displayName || entity.name) :
            [entity.displayName, entity.name, entity.defaultTableName].filter(Boolean).join(' '),
        name: id,
        nowClass: entity,
        nowCompoment: this.agg.compomentIdMap && this.agg.compomentIdMap[entity.componentID],
        fieldQuery: '',
        keysOnly: false,
        exportingExcel: false,
        advancedRowCount: null,
        columnFilters,
        tableData,
      })
    },
    handleTreeTopIconClick() {
      this.$refs.tree.$el.scrollTop = 0;
    },
    handleTreeNodeClick(data, node, treeNode, e) {
      console.log('[NC_DICT] 点击左侧树节点', { name: data && data.name, displayname: data && data.displayname, type: data && data.type })
      if (!data || data.type == 0) {
        return;
      }

      this.gotoClass(data, 3);
    },
    /**
     * 后退
     */
    gotoBack() {
      console.log('[NC_DICT] 点击后退', { index: this.historyClassIdsIndex })
      if (this.historyClassIdsIndex > 0) {
        --this.historyClassIdsIndex
        this.gotoClass({ id: this.historyClassIds[this.historyClassIdsIndex] }, 4)
      }
    },
    gotoForward() {
      if (this.historyClassIdsIndex < this.historyClassIds.length - 1) {
        ++this.historyClassIdsIndex
        this.gotoClass({ id: this.historyClassIds[this.historyClassIdsIndex] }, 5)
      }
    },
    tableColumnFilter(attr, value, row) {
      return row && String(row[attr]) === String(value)
    },
    expandByOpenTabs() {
      console.log('[NC_DICT] 点击在树中定位', this.showTabsValue)
      this.showLeftTree = true
      this.$nextTick(() => {
        if (!this.$refs.tree) return
        this.$refs.tree.setCurrentKey(this.showTabsValue)
        let node = this.$refs.tree.getNode(this.showTabsValue)
        while (node && node.parent) {
          node = node.parent
          node.expand()
        }
        this.$nextTick(() => {
          const current = this.$refs.tree.$el.querySelector('.is-current')
          if (current) current.scrollIntoView({ block: 'nearest' })
        })
      })
    },
    switchExpandAll() {
      console.log('[NC_DICT] 点击全展开/收起, 切换后=', !this.treeExpanded)
      this.treeExpanded = !this.treeExpanded;

      this.$refs.tree.store.defaultExpandAll = this.treeExpanded;
    },
    nameFilterMethod(value, row) {
      return this.tableColumnFilter("name", value, row);
    },
    displayNameFilterMethod(value, row) {
      return this.tableColumnFilter("displayName", value, row);
    },
    fieldNameFilterMethod(value, row) {
      return this.tableColumnFilter("fieldName", value, row);
    },
    fileTypeFilterMethod(value, row) {
      return this.tableColumnFilter("fileType", value, row);
    },
    fileTypeDescFilterMethod(value, row) {
      return this.tableColumnFilter("fileTypeDesc", value, row);
    },
    nullableFilterMethod(value, row) {
      return this.tableColumnFilter("nullable", value, row);
    },
    refModelDescFilterMethod(value, row) {
      return this.tableColumnFilter("refModelDesc", value, row);
    },
    defaultValueFilterMethod(value, row) {
      return this.tableColumnFilter("defaultValue", value, row);
    },
    descriptionFilterMethod(value, row) {
      return this.tableColumnFilter("description", value, row);
    },
    tableRowClassName({row, rowIndex}) {
      if (row.isKey == true) {
        return "table-row-pk";
      }
      return "";
    },
    // 只有真实实体（classType 201 且有物理表）才是可跳转的蓝色引用，基础类型只显示名称。
    // Only real entities are clickable references; primitive types only show their name.
    isEntityReference(row) {
      const mdclass = this.classById(row && row.dataType)
      return !!(mdclass && mdclass.defaultTableName &&
        (mdclass.classType == null || Number(mdclass.classType) === 201))
    },
    buildTableRefModelDescColumnValue(row) {
      if (!row) return ''
      const refDesc = String(row.refModelDesc || '')
      if (refDesc === '枚举') return refDesc + '-' + (row.dataType || '')

      const mdclass = this.classById(row.dataType)
      if (mdclass && mdclass.defaultTableName &&
          (mdclass.classType == null || Number(mdclass.classType) === 201)) {
        return [mdclass.displayName, mdclass.defaultTableName].filter(Boolean).join(' ')
      }
      return (mdclass && mdclass.displayName) || refDesc
    },
    handleTabsEdit(targetName, action) {
      console.log('[NC_DICT] 页签编辑操作', { targetName, action })
      if (action === "remove") {
        let tabs = this.tabsList;
        let activeName = this.showTabsValue;
        if (activeName == targetName) {
          tabs.forEach((tab, index) => {
            if (tab.name == targetName) {
              let nextTab = tabs[index + 1] || tabs[index - 1];
              if (nextTab) {
                activeName = nextTab.name;
              }
            }
          });
        }

        this.tabsList = tabs.filter((tab) => tab.name !== targetName)
        this.showTabsValue = this.tabsList.length ? activeName : ''

      }
    },
    buildTableClassTypeName(item) {

      return `${item.nowClass.displayName || "未知"}(${
          item.nowClass.defaultTableName || "未知表名"
      })  (${this.classTypeName[item.nowClass.classType] || "未知类型"})`;
    },
    closeAllTab() {
      console.log('[NC_DICT] 点击关闭全部页签')
      this.tabsList = [];
      this.showTabsValue = "";
      this.historyClassIds = [];
      this.historyClassIdsIndex = -1;
    },
  },
  // 按字典恢复目录布局和偏好，使不同项目的离线字典各自记住设置。
  // Restore sidebar and display preferences per dictionary so different projects keep their own settings.
  created() {
    try {
      const state = JSON.parse(localStorage.getItem(this.storageKey) || '{}')
      if (Array.isArray(state.favorites)) this.favorites = state.favorites
      if (Array.isArray(state.recent)) this.recentObjects = state.recent
      if (Number.isFinite(state.sidebarWidth)) this.sidebarWidth = Math.min(600, Math.max(220, state.sidebarWidth))
      if (state.columns) this.tableShowColumns = { ...this.tableShowColumns, ...state.columns }
      if (typeof state.showLeftTree === 'boolean') this.showLeftTree = state.showLeftTree
      if (typeof state.pinObjectHeader === 'boolean') this.pinObjectHeader = state.pinObjectHeader
      if (typeof state.advancedFieldView === 'boolean') this.advancedFieldView = state.advancedFieldView
    } catch (error) {
      // The page remains usable with storage disabled.
    }
  },
  mounted() {
    console.log('[NC_DICT] ========== 组件 mounted ==========', {
      classMap数量: this.agg && this.agg.classMap ? Object.keys(this.agg.classMap).length : 0,
      modules数量: this.treeData ? this.treeData.length : 0,
      ncVersion: this.agg && this.agg.ncVersion,
      高级视图默认: this.advancedFieldView
    })
    if (typeof ResizeObserver !== 'undefined') this.fieldViewportObserver = new ResizeObserver(this.sizeFieldViewport)
    window.addEventListener('resize', this.sizeFieldViewport)
    this.observeFieldViewport()
  },
  beforeDestroy() {
    this.stopResize()
    if (this.fieldViewportObserver) this.fieldViewportObserver.disconnect()
    window.removeEventListener('resize', this.sizeFieldViewport)
  },
  data() {
    let agg = window.agg;
    console.log('[NC_DICT] ========== 数据初始化 data() ==========', {
      hasAgg: !!agg,
      classMap数量: agg && agg.classMap ? Object.keys(agg.classMap).length : 0,
      modules数量: agg && Array.isArray(agg.modules) ? agg.modules.length : 0
    })
    // 统计全量枚举字段，便于确认数据里本来就有枚举
    if (agg && agg.classMap) {
      let enumCnt = 0, totalField = 0
      Object.keys(agg.classMap).forEach(k => {
        const ps = agg.classMap[k] && agg.classMap[k].perperties
        if (Array.isArray(ps)) ps.forEach(p => {
          totalField++
          if (p && typeof p.description === 'string' && p.description.trim().startsWith('[')) enumCnt++
        })
      })
      console.log('[NC_DICT] 全量字段数=', totalField, ' 疑似枚举字段数(description以[开头)=', enumCnt)
    }

    return {
      filterText: "",
      favorites: [],
      recentObjects: [],
      sidebarWidth: 298,
      // 新打开的字典默认支持树形展开，已有的显示偏好仍由本地设置恢复。
      // Default new dictionaries to the tree view and restore any saved display preference.
      advancedFieldView: true,
      pinObjectHeader: true,
      fieldTableHeight: 360,
      agg: agg,
      treeData: agg && Array.isArray(agg.modules) ? agg.modules : [], //左侧树
      totalClassVONum: agg && agg.classMap ? Object.keys(agg.classMap).length : 0, //实体总计数量
      defaultProps: {
        children: "childs",
        label: (row, node) => {
          return this.treeShowNames
              .map((k) => (k == "type" ? this.treeTypeName[row.type] || "" : row[k]))
              .join(" ");
        },
      },

      showTabsValue: "",
      tabsList: [],

      classTypeName: {
        201: "实体*",
        203: "枚举@",
        206: "业务接口$",
      },
      treeTypeName: {
        201: "*",
        203: "@",
        206: "$",
      },
      historyClassIds: [],
      historyClassIdsIndex: -1,
      tableShowColumns: {
        name: true,
        displayName: true,
        fieldName: true,
        fileTypeDesc: false,
        nullable: true,
        refModelDesc: true,
        defaultValue: false,
        description: true,
      },
      hideDefFields: false,
      hideRefFields: false,
      onleyShowDefFields: false,
      searchIncloudProperts: true,
      treeShowNames: ["displayname", "defaultTableName"],
      treeShowNamesOptions: [
        {
          value: "type",
          label: "类型",
        },
        {
          value: "name",
          label: "编码",
        },
        {
          value: "displayname",
          label: "名称",
        },
        {
          value: "defaultTableName",
          label: "表名",
        },
        {
          value: "id",
          label: "ID",
        },
      ],
      treeSearchPlaces: [1, 2, 3, 4, 5, 6, 7],
      treeSearchPlacesOptions: [
        {
          value: 1,
          label: "树-名称",
        },
        {
          value: 2,
          label: "树-编码",
        },
        {
          value: 3,
          label: "树-表名",
        },
        {
          value: 4,
          label: "VO类",
        },
        {
          value: 5,
          label: "单据编码",
        },
        {
          value: 6,
          label: "单据名称",
        },
        {
          value: 7,
          label: "节点编码",
        },
        {
          value: 8,
          label: "属性列表",
        },
        {
          value: 9,
          label: "重量端节点名",
        },
        {
          value: 10,
          label: "重量端XML配置",
        },
        {
          value: 11,
          label: "轻量端页码编码",
        },
        {
          value: 12,
          label: "轻量端页码地址",
        },
      ],
      searchAutoLower: true,
      showSettingPanel: false,
      showSimpleClassName: true,
      tabTitleJustShowDisplayname: true,
      showLeftTree: true,
      notShowCalculation: true,
      notShowDynamic: false,
      treeExpanded: false,
      treeDefaultExpandedKeys: [],
    };
  },
};
</script>

<style>
:root {
  --dictionary-border: #dce5e9;
  --dictionary-muted: #5c6b78;
  --dictionary-surface: #f3f7f8;
  --dictionary-ink: #172732;
}
body {
  margin: 0;
  color: var(--dictionary-ink);
  background: var(--dictionary-surface);
  font-family: "Inter", "Microsoft YaHei UI", system-ui, sans-serif;
}
.left-div-aside {
  position: relative;
  height: 100vh;
  padding: 20px 14px;
  box-sizing: border-box;
  background: #fff;
  border-right: 1px solid var(--dictionary-border);
}
.sidebar-title { font-size: 15px; font-weight: 650; margin-bottom: 12px; }
.left-filterText { margin-bottom: 12px; }
.filter-tree { max-height: calc(100vh - 124px); overflow: auto; }
.filter-tree .el-tree-node__content { min-width: max-content; }
.resize-handle {
  position: absolute;
  top: 0;
  right: 0;
  bottom: 0;
  width: 6px;
  cursor: ew-resize;
}
.resize-handle:hover, .resize-handle:focus { background: #92b8c4; outline: none; }
.main-div { min-width: 0; height: 100vh; }
.main-button-backs-div { min-width: 0; padding: 12px 16px; overflow-y: scroll; }
/* 预留滚动条宽度，避免工具栏换行和表格高度反复触发彼此重排。
   Reserve scrollbar space so toolbar wrapping and table sizing cannot trigger a layout loop. */
@supports (scrollbar-gutter: stable) {
  .main-button-backs-div { overflow-y: auto; scrollbar-gutter: stable; }
}
.navigation-toolbar, .field-toolbar {
  display: flex;
  gap: 8px 12px;
  align-items: center;
  flex-wrap: wrap;
}
.field-count, .footer-info { color: var(--dictionary-muted); font-size: 12px; }
.navigation-toolbar { margin-bottom: 8px; gap: 4px 8px; }
.navigation-toolbar .el-button { padding: 5px 9px; font-size: 12px; }
.navigation-toolbar .el-button + .el-button, .field-toolbar .el-button + .el-button { margin-left: 0; }
.dictionary-empty {
  padding: 64px 20px;
  background: #fff;
  border: 1px solid var(--dictionary-border);
  border-radius: 12px;
  text-align: center;
}
.dictionary-empty i { color: #28747e; font-size: 28px; }
.dictionary-empty h2 { font-size: 19px; font-weight: 650; }
.dictionary-empty p { color: var(--dictionary-muted); font-size: 14px; }
.main-title-div {
  background: white;
  border: 1px solid var(--dictionary-border);
  border-radius: 8px;
  padding: 12px 14px;
  line-height: 1.9;
}
.main-tabs { --object-tab-height: 30px; }
.main-tabs > .el-tabs__header { margin-bottom: 6px; }
.main-tabs > .el-tabs__header .el-tabs__item {
  height: var(--object-tab-height);
  line-height: var(--object-tab-height);
  padding: 0 11px;
  font-size: 12px;
}
.main-tabs > .el-tabs__header .el-tabs__nav-prev, .main-tabs > .el-tabs__header .el-tabs__nav-next {
  line-height: var(--object-tab-height);
}
/* 移除页签内容的裁剪，固定定位才能使用右侧主区作为滚动容器。
   Let the sticky tabs and toolbar use the main pane as their scroll container. */
.main-tabs.pin-object-header > .el-tabs__content { overflow: visible; }
.main-tabs.pin-object-header > .el-tabs__header {
  position: sticky;
  top: 0;
  z-index: 12;
  box-sizing: border-box;
  min-height: var(--object-tab-height);
  margin-bottom: 0;
  background: var(--dictionary-surface);
}
.main-tabs.pin-object-header .object-header {
  position: sticky;
  top: var(--object-tab-height);
  z-index: 11;
  background: var(--dictionary-surface);
}
.main-tabs.pin-object-header .main-title-div { max-height: 28vh; overflow: auto; }
.object-header { display: flow-root; padding-top: 10px; }
.main-tabs:not(.pin-object-header) .object-header { padding-top: 0; }
.main-title-div { overflow-wrap: anywhere; }
.goto-button-div {
  display: flex;
  align-items: center;
  gap: 6px;
  max-width: 100%;
  padding: 2px 0;
  overflow-x: auto;
  overscroll-behavior-inline: contain;
  scrollbar-width: thin;
}
.goto-button-div .goto-button { flex: 0 0 auto; margin: 0; padding: 4px 8px; white-space: nowrap; }
.field-toolbar { margin: 14px 0 10px; }
.field-toolbar .el-input { flex: 1 1 220px; max-width: 420px; }
.props-table-div { border-radius: 8px; overflow: hidden; border: 1px solid var(--dictionary-border); }
/* 普通字段和子实体各用一组浅色条纹，并为悬停、选中保留反馈。
   Use separate subtle stripes for root and child fields while preserving hover and selection. */
.props-table-div .el-table__row { --field-row-bg: #fff; }
.props-table-div .el-table__row.el-table__row--striped { --field-row-bg: #f0f3f7; }
.props-table-div .el-table__row.advanced-reference-field { --field-row-bg: #edf7fd; }
.props-table-div .el-table__row.advanced-reference-field.el-table__row--striped { --field-row-bg: #dfeefa; }
.props-table-div .el-table__row.reference-parent-pinned { --field-row-bg: #e1edf4; }
.props-table-div .el-table__row.hover-row, .props-table-div .el-table__row:hover { --field-row-bg: #edf3fa; }
.props-table-div .el-table__row.current-row { --field-row-bg: #dfedf9; }
.props-table-div .el-table.el-table--striped .el-table__body .el-table__row > td.el-table__cell {
  background: var(--field-row-bg);
}
/* Element 取消 height 时会保留旧的行内高度，恢复页面滚动时覆盖该高度。
   Element retains the last inline height when its height prop is unset, so clear it for page scrolling. */
.main-tabs:not(.pin-object-header) .props-table-div .el-table { height: auto !important; }
.el-table .table-row-pk { color: #146975; font-weight: 600; }
.footer-info {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  align-items: center;
  gap: 4px 8px;
  padding: 4px 12px;
  border-top: 1px solid var(--dictionary-border);
}
.footer-info .el-tag { height: auto; line-height: 22px; white-space: normal; }
.left-treeShowNames, .left-searchPlaces { width: 100%; margin: 5px 0; }
.left-div-aside-setting .el-drawer__body { padding: 0 20px; overflow: auto; }
@media (max-width: 760px) {
  .main-button-backs-div { padding: 12px; }
  .left-div-aside { max-width: 42vw; padding: 12px 8px; }
}
</style>
