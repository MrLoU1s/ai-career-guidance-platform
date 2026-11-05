import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'

// Self-hosted fonts (Decision 53, D10): bundled with the app, so the browser never calls a font host
// (NFR-06, NFR-07). Only the weights the screens use are imported: Lexend 600 for headings,
// Source Sans 3 at 400 and 600 for body text.
import '@fontsource/lexend/600.css'
import '@fontsource/source-sans-3/400.css'
import '@fontsource/source-sans-3/600.css'
// The contract's font (Decision 115): the system font on Apple devices, its free equivalent elsewhere. One variable file for every weight, fetched
// only where -apple-system does not match, so an Apple device never downloads it.
import '@fontsource-variable/inter'
import './index.css'

import { App } from './App.jsx'

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
