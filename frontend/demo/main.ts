import { createApp } from 'vue'
import DemoShell from './DemoShell.vue'
import '../src/style.css'
import '../src/workspace.css'
import '../src/motion.css'
import '../src/customization-panels.css'
import '../src/native-integration.css'

// No Jiayu bridge is injected. Native storage, engines, permissions and AI stay unavailable.
createApp(DemoShell).mount('#app')
