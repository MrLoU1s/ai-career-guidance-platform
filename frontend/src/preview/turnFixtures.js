// Real answers for the development-only preview of the assistant's turn (Sprint 8C.3; Decision 114(f)). Each is copied word for word
// from the laptop's database (messages 550, 552, 554 and 373, written by the hosted model for the throwaway students of Sprint 8A on
// 2026-11-04), with the sources the stored message names. Nothing here is personal: the students were made up, and the answers are the
// platform's careers guidance. A stall, an error and a Stop cannot be produced on demand, so the preview draws them from these.

export const KB_QUESTION = 'How should I write a CV for my first internship in Kenya?'

export const KB_ANSWER = {
  messageId: 550,
  sender: 'ASSISTANT',
  content: `Here's what the platform's guidance says, plus how it applies to a first internship.

Start from the advert. Write your CV to match the job and organisation you are applying to, beginning with the advert, which usually gives the job description, the essential criteria and details about the organisation [1]. Then highlight the skills you have that the employer has asked for [1]. A CV's purpose is to show an employer that you meet the requirements of the role, and since employers decide quickly who to interview, it works best when it is clear and easy to read [2].

Show skills with evidence. Build the CV around the skills the job description asks for, and explain how your transferable skills connect to the role, including skills from volunteering, part-time work and leadership positions [3]. The STAR method — situation, task, action, result — is a way to describe what you did in each role [4]. For a first job, focus on skills learned through projects, work experience or volunteering, and you can include interests and hobbies that show skills, such as captaining a sports team showing leadership and organisation [4].

On layout, a Kenyan recruitment firm says there is no single format you must follow, but the layout should be simple and professional, with a standard font at a sensible size and no mixing of fonts or colours [5]. It also says to arrange the CV to suit the role: put experience before education when an advert stresses years of experience, and reverse that when the role puts education first [5]. That second point is UK guidance, and practice in Kenya may differ [1].

For you specifically, your projects, coursework and any teaching or volunteering you have done are the natural place to show evidence, since you may not have formal work experience yet. Keep each entry to what you actually did and the result.

One Kenyan document to know about: the Kenya Revenue Authority lists applying for a job among the reasons people need a tax compliance certificate, and says that for jobs the certificate is required once you have been offered the job [6]. So you don't need it to apply, but it is worth knowing it comes later.

A CV review would give you specific feedback against a particular internship advert.`,
  retrievedFrom: [
    { documentId: 'cv-tailoring', title: 'Tailoring and updating a CV' },
    { documentId: 'cv-content', title: 'CV content: what to include and how to show your skills' },
    { documentId: 'skills-with-evidence', title: 'Showing common skills with evidence' },
    { documentId: 'cv-kenyan-recruiter-advice', title: 'CV advice from a Kenyan recruitment firm' },
    { documentId: 'application-clearances-kenya', title: 'Clearance documents for job applications in Kenya' },
  ],
  citations: [
    { number: 1, source: 1 },
    { number: 2, source: 2 },
    { number: 3, source: 3 },
    { number: 4, source: 2 },
    { number: 5, source: 4 },
    { number: 6, source: 5 },
  ],
  webSources: [],
  rateable: true,
  regenerable: true,
  actions: [{ kind: 'OPEN', label: 'Coach my CV', target: 'CV_REVIEW' }],
}

export const WEB_QUESTION = 'What is the typical starting pay for a graduate data analyst in Nairobi this year?'

export const WEB_ANSWER = {
  messageId: 552,
  sender: 'ASSISTANT',
  content: `From the web

This is not from the platform's checked knowledge base, and I could not find a figure for a graduate data analyst's starting pay in Nairobi for this year.

The closest figure I found is a Government of Kenya report on business process outsourcing, which lists a monthly salary of about $787 for a data analyst in Kenya's ITES and KPO sector, described as 8% lower than the peer average [W2]. That is a sector comparison figure, not a graduate starting salary, and the page does not give a year for it.

For public-sector context, a Public Service Commission advert for Economist II/Statistician II posts lists a basic salary scale of Ksh 41,420 to Ksh 57,230 per month, plus house allowance of Ksh 9,600 to Ksh 16,500 and a commuter allowance of Ksh 5,000 [W1]. That is a different role from data analyst, so treat it only as a rough reference point.

The platform has no career profile for data analyst, so I can't give you checked guidance on the role itself. If you want, I can look at a related profile such as Operations Research Analyst or Machine Learning Engineer, or you could check what employers are advertising for entry-level analyst roles.`,
  retrievedFrom: [],
  citations: [],
  webSources: [
    {
      number: 1,
      site: 'Institution of Engineers of Kenya',
      title: 'Page 1 of 45 PUBLIC SERVICE COMMISSION Our Vision “A citizen ...',
      url: 'https://www.iekenya.org/sites/default/files/vacancies/2025-06/3.%20ADVERT%20-%20MINISTRIES%20%26%20STATE%20DEPARTMENTS%2017.06.2025.pdf',
      readOn: '4 November 2026',
    },
    {
      number: 2,
      site: 'Government of Kenya',
      title: 'Investment opportunities in Kenya for Business Process Outsourcing ...',
      url: 'https://www.investkenya.go.ke/wp-content/uploads/2025/12/Invest-Kenya-BPO-Sector-Pack.pdf',
      readOn: '4 November 2026',
    },
  ],
  rateable: true,
  regenerable: true,
  actions: [
    { kind: 'SAY', label: 'What skills do entry-level data analyst adverts in Kenya usually ask for?', target: 'SAY' },
    { kind: 'SAY', label: 'How can I build a portfolio that shows my Python and SQL work?', target: 'SAY' },
    { kind: 'SAY', label: "Which careers in the platform's dataset are closest to data analysis?", target: 'SAY' },
  ],
}

export const CARD_QUESTION = 'What does a database administrator do day to day?'

export const CARD_ANSWER = {
  messageId: 554,
  sender: 'ASSISTANT',
  content: `Here's what the platform's profile says about the work.

Day to day, a database administrator administers, tests and implements computer databases using database management systems, and coordinates changes to them [1]. A big part of the role is keeping databases healthy: identifying, investigating and resolving issues with database performance, capacity and scalability [1]. Many also plan and put in place security measures to protect the data [1].

The tasks O*NET links to the role include updating database information, creating databases to store electronic data, developing security policies and procedures, and implementing security measures for systems [4]. The skills it draws on include programming, operations analysis, complex problem solving, judgement and decision making, and systems evaluation [2]. Tools and technology listed as typical of the field include Python, SQL Server, MySQL, Oracle Java, AWS, Azure, Tableau and Git [5].

The profile also notes that the related field of study is Information Communication Technology, and that degrees are placed through KUCCPS, with 2025/2026 eligibility at KCSE mean grade C+ or above, though you should confirm current requirements with KUCCPS [6][8].

Since you've already practised an interview for this role, it may help to look at the profile again with that in mind.`,
  retrievedFrom: [{ documentId: 'profile-c028', title: 'Database Administrator: career profile' }],
  citations: [1, 2, 4, 5, 6, 8].map((number) => ({ number, source: 1 })),
  webSources: [],
  rateable: true,
  cards: [
    {
      type: 'CAREER_FACTS',
      title: 'Database Administrator',
      source: { title: 'Database Administrator: career profile', documentId: 'profile-c028' },
      careerId: 'C028',
      industry: 'Information and Communications Technology Professionals',
      description:
        'Administer, test, and implement computer databases, applying knowledge of database management systems. Coordinate changes to computer databases. Identify, investigate, and resolve database performance issues, database capacity, and database scalability. May plan, coordinate, and implement security measures to safeguard computer databases.',
      entryRoutes:
        'Training in Information Communication Technology; degrees are placed via KUCCPS (2025/2026 eligibility: KCSE mean grade C+ or above). Confirm current requirements with KUCCPS.',
      relatedFields: ['Information Communication Technology'],
      knowledgeAreas: ['Computers and Electronics', 'Telecommunications', 'Engineering and Technology', 'Customer and Personal Service', 'Mathematics'],
      requiredSkills: ['Programming', 'Operations Analysis', 'Complex Problem Solving', 'Judgment and Decision Making', 'Systems Evaluation'],
      workActivities: [
        'Update computer database information',
        'Create databases to store electronic data',
        'Develop computer or information security policies or procedures',
        'Implement security measures for computer or information systems',
      ],
      toolsAndTechnology: ['Python', 'Oracle Java', 'Microsoft SQL Server', 'Amazon Web Services AWS software', 'Microsoft Azure software', 'MySQL', 'Tableau', 'Git'],
    },
  ],
  actions: [
    { kind: 'OPEN', label: 'Practise an interview for Database Administrator', target: 'INTERVIEW', career_id: 'C028' },
    { kind: 'SAY', label: 'What does a typical career path into database administration look like?', target: 'SAY' },
    { kind: 'SAY', label: 'How does this compare with data analyst work?', target: 'SAY' },
  ],
}

export const MEMORY_QUESTION = 'Please remember that I want to work in Mombasa.'

export const MEMORY_ANSWER = {
  messageId: 373,
  sender: 'ASSISTANT',
  content: 'I can remember that for next time. Nothing is kept unless you press Remember.',
  retrievedFrom: [],
  rateable: false,
  cards: [{ note: 'I want to work in Mombasa', type: 'CONFIRM', action: 'REMEMBER', prompt: 'Remember “I want to work in Mombasa”?' }],
}

/** The first words of an answer, as the stream had them part-way, or as a Stop would leave them. */
export const firstWords = (answer, paragraphs) => answer.content.split('\n\n').slice(0, paragraphs).join('\n\n')
