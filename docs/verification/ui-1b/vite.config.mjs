// UI-1B 격리 검증용 Vite 설정: 이 폴더의 harness.html만 제공하고 제품 코드는 UI1B_SRC(기본 frontend/src)에서 읽는다.
// 실행: UI1B_SRC=<frontend/src 경로> node <frontend>/node_modules/vite/bin/vite.js --config docs/verification/ui-1b/vite.config.mjs --port 5188 --strictPort
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const frontend = path.resolve(here, '../../../frontend')
const src = process.env.UI1B_SRC ? path.resolve(process.env.UI1B_SRC) : path.join(frontend, 'src')
const { default: react } = await import(pathToFileURL(path.join(frontend, 'node_modules/@vitejs/plugin-react/dist/index.js')).href)

export default {
  root: here,
  plugins: [react()],
  resolve: {
    alias: {
      '@src': src,
      react: path.join(frontend, 'node_modules/react'),
      'react-dom': path.join(frontend, 'node_modules/react-dom'),
      'react-router-dom': path.join(frontend, 'node_modules/react-router-dom'),
    },
    dedupe: ['react', 'react-dom'],
  },
  server: { host: '127.0.0.1', fs: { strict: false } },
}
