import type { Basis, Read, ReadLine, ReadRequest, Statement } from './api.ts';
import { ITEMS, plainCheck } from './stocks.ts';

export interface ReadValues {
  periodEnd: string;
  basis: Basis;
  balanceSheet: string;
  profitAndLoss: string;
}

const LAST_PAGE = 1000;
const MOST_PAGES = 10;

/** "41, 43-44" as page numbers, or null if it is not that. */
export function pageList(text: string, most: number = MOST_PAGES): number[] | null {
  const pages: number[] = [];
  for (const part of text.split(',').map((one) => one.trim()).filter(Boolean)) {
    const match = /^(\d{1,4})(?:\s*-\s*(\d{1,4}))?$/.exec(part);
    const first = Number(match?.[1]);
    const last = Number(match?.[2] ?? match?.[1]);
    if (!match || first < 1 || last < first || last > LAST_PAGE || last - first >= most) {
      return null;
    }
    for (let page = first; page <= last; page++) {
      pages.push(page);
    }
  }
  return pages.length > most ? null : pages;
}

export function readBody(values: ReadValues): { body?: ReadRequest; problem?: string } {
  if (values.periodEnd === '') {
    return { problem: 'Give the date the year ends.' };
  }
  const balanceSheet = pageList(values.balanceSheet);
  const profitAndLoss = pageList(values.profitAndLoss);
  if (!balanceSheet || !profitAndLoss) {
    return { problem: `Pages are numbers from 1 to ${LAST_PAGE}, at most ${MOST_PAGES} in a box, such as 88 or 88-89, 91.` };
  }
  const pages = {
    ...(balanceSheet.length > 0 && { balanceSheet }),
    ...(profitAndLoss.length > 0 && { profitAndLoss }),
  };
  return {
    body: { periodEnd: values.periodEnd, basis: values.basis, pages: Object.keys(pages).length > 0 ? pages : null },
  };
}

const nameOf = (code: string) => ITEMS[code.toUpperCase()] ?? code;

const REASONS: [RegExp, (name: string) => string][] = [
  [/^([a-z_]+) has no second witness$/, (name) => `Nothing else confirms “${name}”.`],
  [/^the previous year column of ([a-z_]+) is not confirmed$/, (name) => `Nothing confirms last year’s column for “${name}”.`],
  [/^([a-z_]+) differs from another reading$/, (name) => `“${name}” differs from another reading.`],
  [/^([a-z_]+) differs from the accepted figures$/, (name) => `“${name}” differs from the figures you already accepted.`],
];

export const OWNER_DECIDES = 'read from a PDF by code: held until the owner decides';

/** The engine's words for why a reading waits, in the owner's. */
export function plainReason(reason: string): string {
  if (reason === OWNER_DECIDES) {
    return 'Accepting on its own is switched off for this version of the reader, so you decide.';
  }
  for (const [pattern, words] of REASONS) {
    const match = pattern.exec(reason);
    if (match) {
      return words(nameOf(match[1]));
    }
  }
  return `${plainCheck(reason).replace(/\.$/, '')}.`;
}

export const reasonsOf = (...lists: string[][]) => [...new Set(lists.flat())];

/** One line of what an automatic acceptance rested on. Internal numbers are not shown. */
export function plainEvidence(evidence: string): string {
  const version = /^reader version (.+)$/.exec(evidence);
  if (version) {
    return `Reader version ${version[1]}.`;
  }
  const match = /^([a-z_]+)( previous year)?: (.+)$/.exec(evidence);
  if (!match) {
    return evidence;
  }
  const [, code, before, found] = match;
  const what = found.startsWith('in a ')
    ? 'inside a sum that adds up'
    : found.startsWith('agrees with statement')
      ? 'agrees with figures already stored'
      : before
        ? 'agrees with another document'
        : 'the same in another document';
  return `${nameOf(code)}${before ? ', year before' : ''}: ${what}.`;
}

const REFUSALS: [string, string][] = [
  [
    'Only a reading that made a statement',
    'There is no sheet for this reading: it did not make a result of its own. Type the figures from the pages if you need them.',
  ],
  [
    'not about single figures',
    'No sheet is offered, because the doubt is about the whole reading (such as a sum that fails, or a page not found) and not one or two figures, so none of them can be trusted. Type the sheet from the pages.',
  ],
  ['no figure to put', 'Every figure read is in doubt, so there is nothing to put in a sheet. Type the sheet from the pages.'],
  [
    'is rejected',
    'You rejected figures for this year, so the engine will not hand them back in a sheet. Type the sheet from the pages.',
  ],
];

/** Why the sheet of a reading is not given. */
export const plainRefusal = (detail: string) => REFUSALS.find(([part]) => detail.includes(part))?.[1] ?? detail;

export interface FigureRow {
  item: string;
  /** As the server worked it out, in the printed unit; null if not read. */
  value: string | null;
  unitScale: string | null;
  previous: string;
  /** The place in the list of lines of its first one, which its page view is asked for by. */
  index: number;
  pages: number[];
  doubts: string[];
}

const isAbout = (reason: string, code: string) =>
  reason.startsWith(`${code} `) || reason.startsWith(`${code}:`) || reason.startsWith(`the previous year column of ${code} `);

/** A figure made of several printed lines is listed once. */
export function figureRows(lines: ReadLine[], reasons: string[]): FigureRow[] {
  const items = [...new Set(lines.map((line) => line.item!))];
  return items.map((item) => {
    const own = lines.filter((line) => line.item === item);
    const doubts = reasonsOf(
      own.flatMap((line) => (line.problem ? [line.problem] : [])),
      reasons.filter((reason) => isAbout(reason, item.toLowerCase())),
    );
    return {
      item,
      value: own[0].value,
      unitScale: own[0].unitScale,
      // Parts are not added up here, so a figure of several lines shows each printed number.
      previous: own.map((line) => line.previousToken).filter(Boolean).join(' and '),
      index: lines.indexOf(own[0]),
      pages: [...new Set(own.map((line) => line.page))],
      doubts: doubts.map(plainReason),
    };
  });
}

export interface Outcome {
  text: string;
  kind?: 'warn' | 'unk';
}

const UNFINISHED = ['QUEUED', 'READ'];

export const unfinished = (read: Read) => UNFINISHED.includes(read.status);

const WITHOUT_STATEMENT: Record<string, Outcome> = {
  QUEUED: { text: 'Reading now', kind: 'unk' },
  READ: { text: 'Reading now', kind: 'unk' },
  COMPARED: { text: 'Compared only' },
  UNCHANGED: { text: 'Nothing new' },
  NOTHING: { text: 'Nothing read', kind: 'unk' },
  FAILED: { text: 'Could not be read', kind: 'warn' },
};

/** A reading that made a statement stands as that statement does now. */
export function statementOutcome({ status, acceptedBy }: Statement): Outcome {
  if (status === 'HELD') {
    return { text: 'Waiting for you', kind: 'warn' };
  }
  if (status === 'REJECTED') {
    return { text: 'Rejected', kind: 'unk' };
  }
  return { text: acceptedBy === 'CHECKS' ? 'Accepted by checks' : 'Accepted by you' };
}

export function outcome(read: Read | undefined, statements: Statement[]): Outcome {
  if (!read) {
    return { text: 'Not read yet', kind: 'unk' };
  }
  const made = statements.find((statement) => statement.id === read.statementId);
  if (read.status === 'HELD') {
    return made ? statementOutcome(made) : { text: 'Figures read', kind: 'unk' };
  }
  return WITHOUT_STATEMENT[read.status];
}

export const pageImageAddress = (documentId: string, page: number) =>
  `/api/v1/documents/${encodeURIComponent(documentId)}/pages/${page}/image`;
