import { strToU8, zipSync } from 'fflate'
import { fieldRows } from './field-view'

// 离线生成工作簿，文本按单元格字符串写入。 Build the workbook offline and serialize text as string cells.
const office = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships'
const sheet = 'http://schemas.openxmlformats.org/spreadsheetml/2006/main'
const packageRoot = 'http://schemas.openxmlformats.org/package/2006'
const contentType = 'application/vnd.openxmlformats-officedocument.spreadsheetml'

function cell(value, address) {
  if (value == null) return '<c r="' + address + '"/>'
  if (typeof value === 'boolean') return '<c r="' + address + '" t="b"><v>' + Number(value) + '</v></c>'
  if (typeof value === 'number' && Number.isFinite(value)) return '<c r="' + address + '"><v>' + value + '</v></c>'

  const text = String(value)
    .replace(/_x[0-9a-f]{4}_/gi, match => '_x005F_' + match.slice(1))
    .replace(/[\x00-\x08\x0B\x0C\x0E-\x1F\uFFFE\uFFFF]/g, '')
    .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/\r/g, '&#13;')
  return '<c r="' + address + '" t="inlineStr"><is><t xml:space="preserve">' + text + '</t></is></c>'
}

function relationships(type, target) {
  return '<Relationships xmlns="' + packageRoot + '/relationships">' +
    '<Relationship Id="rId1" Type="' + office + '/' + type + '" Target="' + target + '"/>' +
    '</Relationships>'
}

// 在浏览器生成带表头冻结和筛选的 XLSX，离线页面直接写出文件。
// Build an XLSX workbook with frozen headers and filters for direct offline download.
export function fieldsExcel(fields) {
  const rows = fieldRows(fields)
  const columnCount = rows[0].length
  const columnName = index => String.fromCharCode(65 + index)
  const rowXml = rows.map((row, index) => {
    const number = index + 1
    return '<row r="' + number + '">' +
      row.map((value, column) => cell(value, columnName(column) + number)).join('') + '</row>'
  }).join('')

  return zipSync({
    '[Content_Types].xml': strToU8(
      '<Types xmlns="' + packageRoot + '/content-types">' +
      '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>' +
      '<Override PartName="/xl/workbook.xml" ContentType="' + contentType + '.sheet.main+xml"/>' +
      '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="' + contentType + '.worksheet+xml"/>' +
      '</Types>'
    ),
    '_rels/.rels': strToU8(relationships('officeDocument', 'xl/workbook.xml')),
    'xl/_rels/workbook.xml.rels': strToU8(relationships('worksheet', 'worksheets/sheet1.xml')),
    'xl/workbook.xml': strToU8(
      '<workbook xmlns="' + sheet + '" xmlns:r="' + office + '"><bookViews><workbookView/></bookViews>' +
      '<sheets><sheet name="字段" sheetId="1" r:id="rId1"/></sheets></workbook>'
    ),
    'xl/worksheets/sheet1.xml': strToU8(
      '<worksheet xmlns="' + sheet + '">' +
      '<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>' +
      '</sheetView></sheetViews>' +
      '<cols><col min="1" max="' + (columnCount - 1) + '" width="22" customWidth="1"/>' +
      '<col min="' + columnCount + '" max="' + columnCount + '" width="48" customWidth="1"/></cols>' +
      '<sheetData>' + rowXml + '</sheetData>' +
      '<autoFilter ref="A1:' + columnName(columnCount - 1) + rows.length + '"/></worksheet>'
    ),
  })
}
