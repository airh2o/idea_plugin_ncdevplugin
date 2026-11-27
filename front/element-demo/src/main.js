import Vue from 'vue'
import ElementUI from 'element-ui'
import 'element-ui/lib/theme-chalk/index.css'
import 'font-awesome/css/font-awesome.min.css';

import DataDictionary from './components/DataDictionary.vue';

Vue.config.productionTip = false
Vue.prototype.$window = window

Vue.use(ElementUI)

// 侧栏拖动由字典组件自己处理，页面入口只负责挂载 Vue。
// The dictionary component owns sidebar resizing, leaving the entry point responsible for mounting Vue.
new Vue({
    el: '#app',
    render: h => h(DataDictionary)
});


