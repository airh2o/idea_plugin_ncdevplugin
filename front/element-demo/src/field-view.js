import { searchQuery } from './search-query'

export const FIELD_COLUMNS = [
  ['fieldName', '字段编码'], ['name', '属性编码'], ['displayName', '属性名称'],
  ['fileTypeDesc', '字段类型'], ['nullable', '可空'], ['refModelDesc', '引用模型'],
  ['defaultValue', '默认值'], ['description', '说明']
]

// 从未筛选的字段取样，避免筛选时跳列宽。 Sample unfiltered fields so searching does not shift the columns.
export function fieldColumnWidths(fields, refLabel) {
  const caps = { nullable: 94, description: 340, refModelDesc: 400 }
  const widths = {}
  const sampleSize = Math.min(fields.length, 56)
  for (const [key, label] of FIELD_COLUMNS) {
    const padding = key === 'refModelDesc' ? 52 : 40
    const max = caps[key] || 320
    let width = Math.max(key === 'description' ? 154 : 86, textWidth(label) + padding)
    for (let i = 0; i < sampleSize && width < max; i++) {
      const row = fields[sampleSize === 1 ? 0 : Math.floor(i * (fields.length - 1) / (sampleSize - 1))]
      const value = key === 'refModelDesc' ? refLabel(row) : row[key]
      width = Math.max(width, textWidth(value) + padding)
    }
    widths[key] = Math.min(max, width)
  }
  return widths
}

function textWidth(value) {
  let width = 0
  for (const character of String(value == null ? '' : value).slice(0, 100)) {
    width += character.charCodeAt(0) > 255 ? 14 : 8
  }
  return width
}

export function filterFields(fields, query, options = {}) {
  const matcher = searchQuery(query)
  const visible = fields.filter(field => {
    const custom = field.dataType === 'BS000010000100001056' || field.dataType === 'BS000010000100001059'
    if ((options.keysOnly && !field.isKey)
      || (options.hideCalculation && field.calculation)
      || (options.hideDynamic && field.dynamic)
      || (options.onlyCustom ? !custom : (options.hideCustom && custom))
      || (options.hideReferences && field.refModelName)) return false
    return true
  })
  return matcher.empty ? visible : visible.map(field => ({
    // 拼音检索串 py 由导出时预生成（属性名/编码/引用模型/枚举名等的全拼+首字母）。
    // Include the pre-generated pinyin index so full-pinyin and initial queries match.
    field, score: matcher.score([...FIELD_COLUMNS.map(([key]) => field[key]), field.py]),
  })).filter(item => item.score >= 0).sort((a, b) => b.score - a.score).map(item => item.field)
}

export function columnOptions(fields, key) {
  return Array.from(new Set(fields.map(field => field[key])
    .filter(value => value !== null && value !== undefined && value !== '')))
    .map(value => ({ text: String(value), value }))
}

// 溢出内容优先横向滚动，滚到边缘后继续正常滚动页面。
// Scroll overflowing strips horizontally and let the page scroll at either edge.
export function scrollHorizontally(event) {
  const strip = event.currentTarget
  if (event.deltaX || !event.deltaY || strip.scrollWidth <= strip.clientWidth) return
  const before = strip.scrollLeft
  strip.scrollLeft += event.deltaY
  if (strip.scrollLeft !== before) event.preventDefault()
}

export function fieldsSelect(tableName, fields) {
  // 使用物理字段名，并保留当前行顺序。 Use physical column names in the current row order.
  const table = (tableName || '').trim()
  const names = Array.from(new Set(fields.map(field => (field.fieldName || '').trim()).filter(Boolean)))
  return table && names.length ? `select ${names.join(',')} from ${table} where 1=1 ;` : ''
}

const JSON_NUMBER = /^-?(?:0|[1-9]\d*)(?:\.\d+)?(?:e[+-]?\d+)?$/i
const NUMBER_TYPES = /^(?:ufdouble|ufmoney|bigdecimal|biginteger|tinyint|smallint|mediumint|int\d*|integer|short|long|bigint|serial|number|numeric|decimal|float\d*|double(?: precision)?|real|money|singleoption_int|uom)(?:\s+unsigned)?$/
const BOOLEAN_TYPES = /^(?:ufboolean|bool|boolean|bit|switch)$/
const COLLECTION_TYPES = /^(?:array|list|vector|set|multipleoption(?:_int)?|\w+\[\])$/

// 用元数据的逻辑类型生成 JSON 值，避免把 NC 的字符存储布尔值和日期误判为普通文本。
// Use the logical type to keep NC booleans and dates typed correctly even when stored in character columns.
export function fieldsJsonExample(fields, enumValues = () => []) {
  const example = Object.create(null)
  for (const field of fields) {
    const name = (field.fieldName || field.name || '').trim()
    if (name && !Object.prototype.hasOwnProperty.call(example, name)) {
      example[name] = jsonExampleValue(field, enumValues)
    }
  }
  return Object.keys(example).length ? JSON.stringify(example, null, 2) : ''
}

function jsonExampleValue(field, enumValues) {
  const type = String(field.typeName || field.fileTypeDesc || field.fieldType || field.dbtype || field.dataType || '')
    .toLowerCase().replace(/\s*\(.*$/, '').trim()
  const style = String(field.dataTypeStyle || '').toLowerCase()
  const declared = String(field.defaultValue == null ? '' : field.defaultValue)
  const defaultValue = declared.trim() && declared.trim() !== '~' ? declared : ''
  const literal = defaultValue.trim()
  const multi = ['301', '302', '303', '304'].includes(style) || COLLECTION_TYPES.test(style) || COLLECTION_TYPES.test(type)

  if (multi || /^(?:object|json|jsonb|map)$/.test(type)) {
    try {
      const value = JSON.parse(literal)
      if (multi ? Array.isArray(value) : (value && typeof value === 'object')) return value
    } catch (error) {
      // 缺省值或旧版表达式无法当作 JSON 解析时，使用空实例。
      // Use an empty container when the default is absent or uses a legacy expression.
    }
    return multi ? [] : {}
  }

  if (field.refModelDesc === '枚举') {
    const values = enumValues(field).filter(option => option && !option.hidden && option.value != null)
    const option = values.find(entry => String(entry.value) === literal) || values[0]
    if (option) {
      const value = String(option.value)
      const numeric = field.fieldType || field.dbtype || type
      // 数值型枚举用数字；带前导零的文本编码保持原值。 Numeric enums use numbers; keep zero-prefixed codes intact.
      if (NUMBER_TYPES.test(String(numeric).toLowerCase()) && JSON_NUMBER.test(value) && Number.isFinite(Number(value))) {
        return Number(value)
      }
      return option.value
    }
  }

  if (BOOLEAN_TYPES.test(type)) return /^(?:true|y|yes|1|是)$/i.test(literal)
  if (NUMBER_TYPES.test(type)) return JSON_NUMBER.test(literal) && Number.isFinite(Number(literal)) ? Number(literal) : 0
  if (/^(?:ufdatetime|datetime(?:_timestamp)?|timestamp)$/.test(type)) return defaultValue || '2000-01-01 00:00:00'
  if (/^(?:ufdate(?:_begin|_end)?|ufliteraldate|date(?:_mdd)?)$/.test(type)) return defaultValue || '2000-01-01'
  if (/^(?:uftime|time)$/.test(type)) return defaultValue || '00:00:00'
  return defaultValue || ''
}

export function fieldsCsv(fields) {
  const escape = value => {
    let text = value === null || value === undefined ? '' : String(value)
    if (/^[\t\r\n ]*[=+\-@]/.test(text)) text = "'" + text
    return '"' + text.replace(/"/g, '""') + '"'
  }
  return fieldRows(fields).map(row => row.map(escape).join(',')).join('\r\n')
}

// 统一字段导出列，CSV 和 Excel 在同一筛选结果上使用相同表头。
// Share export columns so CSV and Excel label the same filtered rows consistently.
export function fieldRows(fields) {
  const header = FIELD_COLUMNS.map(([, title]) => title)
  return [header, ...fields.map(field => FIELD_COLUMNS.map(([key]) => field[key]))]
}
const decodedEnumValues = new WeakMap()

// 普通表和树表复用原始字段的枚举解析结果。 Share enum decoding across regular and tree rows.
export function enumValuesForField(row) {
  const field = row && (row.fieldSource || row)
  if (!field || typeof field !== 'object') return []
  const raw = field.description
  const cached = decodedEnumValues.get(field)
  if (cached && cached.raw === raw) return cached.values
  let values = []
  try {
    const entries = typeof raw === 'string' && raw.trim().startsWith('[') ? JSON.parse(raw) : raw
    if (Array.isArray(entries)) values = entries.filter(entry => entry && entry.name != null && entry.value != null)
  } catch (error) {
    // 保留非枚举说明文本。 Keep non-enum descriptions as plain text.
  }
  decodedEnumValues.set(field, { raw, values })
  return values
}
