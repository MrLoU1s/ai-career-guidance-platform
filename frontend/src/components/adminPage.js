import { createContext, useContext } from 'react'

/** What the administrator's shell tells a screen about itself: whether it is the root of an area (its heading is for assistive technology on a phone, where the bar names it). */
export const AdminPageContext = createContext({ root: true })

export const useAdminPage = () => useContext(AdminPageContext)
