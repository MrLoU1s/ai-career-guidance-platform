/** A text folded for searching: no case, no accents ("Geologue" finds "Géologue"), so a search matches what a student means (T-14, T-29). */
export const fold = (text) => text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()
