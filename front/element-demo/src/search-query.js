const SEPARATORS = /[\s_./\\:\-]+/g

// 统一实体、字段和列搜索的拆词与排序。 Keep token matching and ranking consistent across dictionary searches.
export function searchQuery(input, ignoreCase = true) {
  const normalize = value => {
    const text = String(value == null ? '' : value).trim()
    return ignoreCase ? text.toLowerCase() : text
  }
  const query = normalize(input)
  const compact = query.replace(SEPARATORS, '')
  const terms = query.split(SEPARATORS).filter(Boolean)
  if (query && !terms.length) terms.push(query)
  return {
    empty: !query,
    score(values) {
      if (!query) return 0
      let score = -1
      const labels = values.map(normalize)
      for (const label of labels) {
        if (label === query) return 100
        if (label.startsWith(query)) score = Math.max(score, 80)
        else if (label.includes(query)) score = Math.max(score, 65)
        if (!compact || !label) continue
        const folded = label.replace(SEPARATORS, '')
        if (folded === compact) score = Math.max(score, 90)
        else if (folded.startsWith(compact)) score = Math.max(score, 75)
        else if (folded.includes(compact)) score = Math.max(score, 60)
      }
      return score >= 0 ? score : terms.every(term => labels.some(label => label.includes(term))) ? 40 : -1
    },
  }
}
