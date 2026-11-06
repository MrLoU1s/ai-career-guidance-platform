import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'

// The contract's font (Decision 115), self-hosted so the browser never calls a font host (Decision 53; NFR-06, NFR-07): the system font on
// Apple devices, Inter, its free equivalent, elsewhere. One variable file for every weight, fetched only where -apple-system does not
// match, so an Apple device never downloads it. Lexend and Source Sans 3 left at 8C.4's tokens layer.
import '@fontsource-variable/inter'
import './index.css'
import { startAppearance } from './appearance.js'

import { App } from './App.jsx'

// the student's choices in Settings > Appearance (design-system.md §24), applied again here so that the font and the browser's colour follow them
startAppearance()

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <App />
    </BrowserRouter>
  </StrictMode>,
)
