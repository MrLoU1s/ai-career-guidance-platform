// The words of the record and CV screens (FR-13; v2 plan 6.18). Nothing here scores, rates or speaks of anyone's chances (FR-05's
// non-outputs). The notice is Decision 100(e)'s, word for word.

export const RECORD_HEADING = 'My record'
export const RECORD_ENTRIES_HEADING = 'Your record'
export const RECORD_INTRO = 'Keep what you have studied, done and built in one place, then make a CV from it for each job.'
export const RECORD_LINK = 'My record'

export const KIND_LABELS = {
  education: 'Education',
  work: 'Work and attachments',
  project: 'Projects',
  activity: 'Activities and volunteering',
  certification: 'Certifications',
  skill: 'Skills',
}
export const KIND_OPTIONS = {
  education: 'Education',
  work: 'Work or attachment',
  project: 'Project',
  activity: 'Activity or volunteering',
  certification: 'Certification',
  skill: 'Skill',
}
export const STATUS_BUTTON = 'Yes, change it'
export const STATUS_LABELS = {
  suggested: 'Suggested (not started)',
  started: 'Started',
  built: 'Built',
}

export const EMPTY_RECORD =
  'Your record is empty. Start from a CV, tell the assistant about something you did, or add an entry.'
// T-15 (Sprint 8C.4, layer 6): what the record says while it loads, and the buttons its empty places end in
export const LOADING_RECORD = 'Loading your record…'
export const EMPTY_START_FROM_CV = 'Start from a CV'
export const NAME_FIRST_VERSION = 'Name your first CV'

export const FROM_CV_HEADING = 'Start from a CV you have'
export const FROM_CV_HELP =
  'Upload a PDF or Word CV. It is read and not kept, and it is divided into entries for you to check: keep the ones that are right.'
export const FROM_CV_BUTTON = 'Choose a CV to divide'
export const SPLITTING = 'Reading your CV…'
export const PROPOSED_HEADING = 'Entries found in your CV'
export const PROPOSED_HELP = 'Nothing is saved until you press Keep. Edit an entry after keeping it if something is not right.'
export const KEEP = 'Keep'
export const SKIP = 'Skip'
export const KEPT = 'Kept'

export const CONVERSATION_HEADING = 'Tell the assistant about it'
export const CONVERSATION_HELP =
  'The assistant asks what it was, why you did it, the tools, your part, the result and a link, then offers it as an entry.'
export const CONVERSATION_BUTTON = 'Tell the assistant about something I did'

export const FORM_ADD_HEADING = 'Add an entry'
export const FORM_EDIT_HEADING = 'Edit the entry'
export const FIELD_KIND = 'Kind'
export const FIELD_TITLE = 'Title'
export const FIELD_TITLE_HELP = 'The degree, job title, project name, activity, certificate or skill.'
export const FIELD_ORGANISATION = 'Organisation'
export const FIELD_ORGANISATION_HELP = 'The institution, employer, club or issuer.'
// Sprint 8E.4: each section's own two fields, and the dates as one group
export const FIELD_LABELS = {
  education: ['Qualification', 'School'],
  work: ['Role', 'Employer'],
  project: ['Project', 'Where you did it'],
  activity: ['Activity', 'Club or group'],
  certification: ['Certificate', 'Issued by'],
  skill: ['Skill', null],
}
export const FIELD_DATES = 'Dates'
export const FIELD_START = 'From'
export const FIELD_END = 'To'
export const FIELD_DATES_HELP = 'As you would write them on a CV, such as Sept 2023 or Present.'
export const FIELD_LINES = 'What you did, one line each'
export const FIELD_LINES_HELP = 'What you did, with what, and the result. At most eight lines.'
export const FIELD_LINK = 'Link'
export const FIELD_LINK_HELP = 'A repository, a demo or a report: its full web address, as your browser shows it.'
export const FIELD_STATUS = 'Status'
export const FIELD_LOCATION = 'Where'
export const FIELD_LOCATION_HELP = 'A town, a campus or Remote. Leave it empty if it does not matter.'
export const FIELD_LINK_HELP_PROJECT =
  'A live site, a repository or a demo: its full web address. It is printed on the CV as plain text, so screening software can read it.'
export const ADD_TO_RECORD = 'Add to my record'
export const ADD_TO_RECORD_AND_CV = 'Add to my record and this CV'
export const DONE = 'Done'
export const SAVING = 'Saving…'
export const CANCEL = 'Cancel'
export const EDIT = 'Edit'
export const DELETE = 'Delete'
/** The undo notice's words after an entry of the record is deleted (T-11). */
export const ENTRY_DELETED = 'Entry deleted.'

// Decision 131 (Sprint 8C.5, after the redesign): the record as tiles, one kind open at a time, each entry's sheet holding its form and its delete.
export const TILES_LABEL = 'Parts of your record'
export const CHOOSE_KIND = 'Choose a part above to see what is in it.'
export const TAP_TO_EDIT = 'Press an entry to edit it'
export const EMPTY_KIND = 'Nothing here yet'
export const SHOW_FEWER = 'Show fewer'
export const showMore = (n) => `Show ${n} more`
export const editEntry = (title) => `Edit ${title}`
export const closeKind = (title) => `Close ${title}`
export const KEEP_IT = 'Keep it'
export const ADD_ENTRY = 'Add an entry'
export const ADD_LABELS = {
  education: 'Add education',
  work: 'Add work or an attachment',
  project: 'Add a project',
  activity: 'Add an activity',
  certification: 'Add a certification',
  skill: 'Add a skill',
}
const NOUNS = {
  education: 'qualification',
  work: 'job or attachment',
  project: 'project',
  activity: 'activity',
  certification: 'certification',
  skill: 'skill',
}
export const emptyKind = (kind) => `Nothing here yet. Add your first ${NOUNS[kind]}.`
/** Asked inside the entry's sheet before it goes; the entry can then be brought back for five seconds. */
export const deleteQuestion = (title) => `Delete “${title}”? You can undo it for a few seconds afterwards.`

export const STORIES_HEADING = 'Stories'
export const STORIES_HELP =
  'Experiences you kept from interview practice or a conversation. Add one to your record if it belongs on a CV, or keep it for interviews only.'
export const ADD_STORY = 'Add to my record'
// Sprint 8E.4: the Stories page, its two tabs, the states and the row at the foot of the record
export const STORIES_ROW = 'Stories'
export const storiesWaiting = (n) => (n === 0 ? 'None waiting' : `${n} waiting`)
export const TAB_TO_FILE = 'To file'
export const TAB_ALL = 'All'
export const LOADING_STORIES = 'Loading your stories…'
export const NO_STORIES = 'No stories kept yet. When you tell an experience in a practice or a conversation, it can wait here for you to keep.'
// stories are kept items of the assistant's memory: with memory off there are none, and the page says why (Decision 138)
export const STORIES_NEED_MEMORY =
  'Stories are kept in the assistant’s memory, which is switched off, so there are none here. Switch memory on to keep the experiences you tell.'
export const OPEN_MEMORY = 'Open Memory'
export const NOTHING_TO_FILE = 'Nothing is waiting to be filed. Every story you kept is under All.'
export const INTERVIEWS_ONLY = 'Interviews only'
export const keepAllForInterviews = (n) => `Keep all ${n} for interviews only`
export const showOlder = (n) => `Show ${n} older`
export const STORY_SHEET_TITLE = 'Story'
export const STATE_LABELS = { 'to-file': 'To file', 'in-record': 'In my record', interviews: 'Interviews only' }
export const fromPractice = (title, when) => `Practice: ${[title, when].filter(Boolean).join(', ')}`
export const fromConversation = (when) => (when ? `Conversation, ${when}` : 'A conversation')
export const FROM_ELSEWHERE = 'Kept earlier'
export const STORY_FOR_INTERVIEWS_DONE = 'Kept for interviews only.'
export const ALL_FOR_INTERVIEWS_DONE = 'All kept for interviews only.'
export const STORY_DELETED = 'Story deleted.'
export const ADDED_TO_RECORD = 'Added to your record.'

export const VERSIONS_HEADING = 'Your CVs'
export const LOADING_VERSIONS = 'Loading your CVs…'
export const NEW_CV = 'New CV'
export const CV_FOR_NOTHING = 'No job description'
export const editedOn = (day) => `Edited ${day}`
export const RECORD_ROW_HELP = 'What you have studied, done and built. Your CVs are made from it.'
export const VERSIONS_HELP = 'Make one CV for each job: choose and order the entries it holds.'
export const NO_VERSIONS = 'You have not made a CV yet.'
export const VERSION_NAME = 'Name of this CV'
export const VERSION_NAME_HELP = 'For example, the job it is for.'
export const VERSION_JOB = 'Job description (optional)'
export const VERSION_NO_JOB = 'None'
// Decision 149: a CV may be aimed at a career, or a direction beyond the catalogue, beside its job description
export const VERSION_CAREER = 'Career it is for (optional)'
export const VERSION_NO_CAREER = 'No career'
export const VERSION_CAREER_HELP = 'Rewordings of its lines and its profile statement speak to this career.'
export const aimedAt = (title) => `For: ${title}`
export const MAKE_VERSION = 'Make a CV'

// ---- one version ----------------------------------------------------------------------------------------------------------
export const PROFILE_LABEL = 'Profile statement (optional)'
export const PROFILE_HELP = 'Two or three sentences about you, in your own words, at the top of the CV.'
export const ENTRIES_HEADING = 'What this CV holds'
export const ENTRIES_HELP =
  'Tick the entries this CV holds, and move them up or down. The CV puts them under the standard headings.'
export const MOVE_UP = 'Move up'
export const MOVE_DOWN = 'Move down'
export const SAVED = 'Saved.'
export const DELETE_VERSION = 'Delete this CV'
/** The sheet that asks before a whole CV goes (T-11): a CV is the student's own work, so it asks first. */
export const DELETE_VERSION_TITLE = 'Delete this CV?'
export const DELETE_VERSION_WARNING =
  'This CV is deleted and cannot be brought back. Your record and its entries stay, and so do your other CVs.'

export const REWORD = 'Suggest a new wording'
export const REWORDING = 'Writing…'
export const REWRITE_LABEL = 'Suggested wording:'
export const REWRITE_ADDS = 'This adds what your line did not say: '
export const REWRITE_ADDS_AFTER = '. Keep it only if it is true, and make sure you can explain it.'
export const USE_REWRITE = 'Use this'
export const KEEP_MINE = 'Keep mine'
export const REWORDED = 'This CV uses a new wording of this entry.'
export const UNDO_WORDING = 'Go back to the record’s wording'

export const PREVIEW_HEADING = 'How it will look'
export const PREVIEW_HELP =
  'One column, black Times New Roman, standard headings. Your name and contact details are added when you download.'
export const PREVIEW_NAME = '[Your name]'
export const PREVIEW_CONTACT = '[Your contact details]'

export const NOTICE =
  'This project is here to show what it could look like on your CV. Build it before you send this CV, and make sure you can ' +
  'explain it in an interview.'
export const NOTICE_LEAD = 'Not built yet: '

export const DOWNLOAD_HEADING = 'Download'
export const DOWNLOAD_HELP =
  'Type your name and contact details here. They stay in this browser, go only into the file, and are never stored on the ' +
  'platform or read by the assistant.'
export const DETAIL_NAME = 'Your name'
export const DETAIL_PHONE = 'Phone'
export const DETAIL_EMAIL = 'Email'
export const DETAIL_TOWN = 'Town'
export const DETAIL_LINK = 'A link (such as LinkedIn)'
export const REFEREES_LABEL = 'Referees'
export const REFEREES_ON_REQUEST = 'Available on request'
export const REFEREES_TYPED = 'Name them'
export const refereeNumber = (n) => `Referee ${n}`
export const REFEREE_NAME = 'Referee’s name'
export const REFEREE_ROLE = 'Role and organisation'
export const REFEREE_CONTACT = 'Phone or email'
export const DOWNLOAD_PDF = 'Download as PDF'
export const DOWNLOAD_WORD = 'Download as Word'
export const DOWNLOADING = 'Making the file…'
export const FORGET_DETAILS = 'Forget these details on this device'
export const FORGOTTEN = 'Forgotten on this device.'
export const NAME_NEEDED = 'Type your name as it should appear on the CV.'

export const COACH_HEADING = 'Coach this CV'
export const COACH_HELP = 'Coaching reads this CV as it reads any other, against its job description.'
export const COACH_BUTTON = 'Coach this CV'
export const COACH_NEEDS_JOB = 'Choose a job description for this CV first, then save it.'

// ---- coaching run and interview --------------------------------------------------------------------------------------------
export const ADD_TO_CV = 'Add to my record'
export const ADDED_TO_CV = 'Added to your record'
export const addedToVersion = (name) => `Added to your record and to “${name}”.`
export const INCLUDE_PROJECTS = 'Include my projects'
export const INCLUDE_PROJECTS_HELP =
  'Questions on up to two projects in your record: what you built, why that way, what went wrong.'
export const PROJECT_QUESTION = 'About your project: '
export const PROJECT_NOT_BUILT = 'You have not marked this project built. This is practice at explaining it before you claim it.'

export const linesOf = (text) =>
  text
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '')

// T-09 (Sprint 8C.4, layer 5): a version's three parts, one at a time.
export const VIEWS_LABEL = 'Parts of this CV'
export const VIEW_CONTENTS = 'Contents'
export const VIEW_PREVIEW = 'Preview'
export const VIEW_DOWNLOAD = 'Download'
export const VIEW_CHECK = 'Check'

// ---- the builder (Sprint 8E.7; Decision 137): the CV's sections in the order a CV is read ---------------------------------------
export const ABOUT_CV = 'About this CV'
export const BUILDER_SECTIONS = 'What goes on this CV'
export const SECTION_CONTACT = 'Contact details'
export const CONTACT_FILLED = 'Filled'
export const CONTACT_NEEDED = 'Needed for download'
export const CONTACT_HELP = 'Used to make the file. Kept in this browser only, never stored on the platform or read by the assistant.'
export const SECTION_PROFILE = 'Profile statement'
export const PROFILE_WRITTEN = 'Written'
export const PROFILE_OPTIONAL = 'Optional'
export const SECTION_REFEREES = 'Referees'
export const REFEREES_NAMED = 'Named'
export const REFEREES_HELP = 'Named referees are kept in this browser only and go only into the file.'
export const NOTHING_IN_RECORD = 'Nothing in your record'
export const inOf = (n, m) => `${n} of ${m}`
export const SECTION_EMPTY = 'This heading is left off the CV until you add an entry.'
export const ADD_HERE = 'Add here'
export const ADD_HERE_HELP = 'Saved to your record too.'
export const SKILLS_TAP = 'Tap a skill to include it or leave it out.'
export const includeEntry = (title) => `Include ${title}`
export const moveUp = (title) => `Move ${title} up`
export const ADD_TO_SECTION = {
  education: 'Add to education',
  work: 'Add to work experience',
  project: 'Add to projects',
  activity: 'Add to activities',
  certification: 'Add to certifications',
  skill: 'Add a skill',
}
export const BUILDER_HEADINGS = {
  education: 'Education',
  work: 'Work experience',
  project: 'Projects',
  activity: 'Activities',
  certification: 'Certifications',
  skill: 'Skills',
}
export const PREVIEW_HELP_BUILDER = 'One column, black Times New Roman, standard headings. It changes as you tick.'
export const DOWNLOAD_HELP_BUILDER = 'The file holds what Preview shows. It is made now and not kept.'
export const NAME_NEEDED_BUILDER = 'Type your name under Contents, in Contact details, first.'

// Check: three lists, never a score (FR-13 rule 23)
export const CHECK_MACHINE = 'Can a machine read it'
export const CHECK_READER = 'Does it make your case'
export const CHECK_ADVERT = 'What the advert asks for'
export const CHECK_ADVERT_HELP =
  'Ticked words appear in this CV. The others are in the advert and not here yet. Add them only if they are true of you.'
export const CHECK_NO_JOB = 'This CV has no job description. Choose one under Contents to see which of its words appear here.'
export const CHECK_NO_WORDS = 'The advert names none of the skills or tools the platform knows, so there is nothing to list.'
export const CHECK_WORDS_FAILED = 'The advert’s words could not be read.'
export const CHECK_PRESENT = 'In this CV'
export const CHECK_ABSENT = 'Not in this CV yet'
export const CHECK_OK = 'Yes'
export const CHECK_LOOK = 'To look at'

// New CV: how it starts (FR-13 rule 24)
export const START_WITH = 'Start with'
export const START_FIT = 'Entries that fit the advert'
export const START_FIT_HELP = 'Chosen on the platform itself by comparing your entries with the advert. You can change them.'
export const START_FIT_NEEDS_JOB = 'With a job description or a career above, it starts from the entries that fit it instead.'
export const START_FIT_CAREER = 'Entries that fit the career'
export const START_FIT_CAREER_HELP = 'Chosen on the platform itself by comparing your entries with the career. You can change them.'
export const START_COPY = 'A copy of another CV'
export const START_COPY_OF = 'Which CV'
export const START_EMPTY = 'Empty'
export const START_ALL = 'Every entry in my record'
export const NOT_FITTED = 'The entries could not be compared with the advert just now, so this CV starts with every entry.'

// CV coaching: a CV made here (FR-13 rule 25)
export const USE_UPLOAD = 'Upload a file'
export const USE_MINE = 'Use one of my CVs'
export const WHICH_CV = 'Which CV'
export const NO_CVS_YET = 'You have not made a CV here yet. Make one under My CVs, or upload a file.'
export const CHOOSE_A_CV = 'Choose one of your CVs first.'

// T-09: a divided CV's many proposed entries can all be kept at once.
export const KEEP_ALL = 'Keep all'

// T-15 (Sprint 8C.4, layer 6): what a CV version says while it loads. The heading is the route's own until the CV's name arrives.
export const LOADING_TITLE = 'CV version'
export const LOADING = 'Loading this CV…'
