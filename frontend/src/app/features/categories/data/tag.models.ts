/**
 * A household's label for transactions (#96, docs/features/transactions.md rules 20–23).
 *
 * Created on the way past, by typing a name on a transaction; renamed, merged and deleted on the
 * Categories page. A tag moves no money and is set by nobody but a person.
 */
export interface Tag {
  id: string;
  /** 1–40 characters, unique in the household ignoring case. Rendered as text, never as markup. */
  name: string;
  /** How many of the household's transactions carry it. */
  transactionCount: number;
}

/** The server's ceilings, mirrored so the form can say so before it is refused. */
export const TAG_NAME_MAX_LENGTH = 40;
export const TAGS_PER_TRANSACTION = 10;
/** A household holds at most this many tags, which is also the largest page the list serves. */
export const TAGS_PER_HOUSEHOLD = 200;

/**
 * A typed name as the server will judge it: trimmed, and `null` when empty or over the length.
 * The server still decides; this only lets the form say so first.
 */
export function cleanTagName(typed: string): string | null {
  const name = typed.trim();
  return name.length >= 1 && name.length <= TAG_NAME_MAX_LENGTH ? name : null;
}

/**
 * A name as the server matches it against another: trimmed, ignoring case. Two names with the same
 * key are the same tag.
 */
export function tagKey(name: string): string {
  return name.trim().toLocaleLowerCase();
}

/** Whether `names` already holds `name`, as the server matches them ({@link tagKey}). */
export function hasTagName(names: readonly string[], name: string): boolean {
  const wanted = tagKey(name);
  return names.some((one) => tagKey(one) === wanted);
}
