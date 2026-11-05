import { Navigate, useLocation, useParams } from 'react-router'

/**
 * An address that moved when the addresses came to follow the tabs (8C.4, layer 5; IA-09): it sends the visitor to the new address,
 * replacing the old one in the history, and takes the query, the fragment and the router's state along, so a saved link and a card's
 * hand-over (a chosen career, a conversation to return to) both still arrive. `to` is the new address, or a function of the old
 * address's parameters.
 */
export function Moved({ to }) {
  const params = useParams()
  const { search, hash, state } = useLocation()
  const target = typeof to === 'function' ? to(params) : to
  return <Navigate to={{ pathname: target, search, hash }} state={state} replace />
}
