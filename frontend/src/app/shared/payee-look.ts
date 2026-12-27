import type { IconName } from './components/icons.generated';

/**
 * How a payee or category looks in a list: its monogram pair, its initials and its category icon
 * (design/README.md, "Monograms" and "Category icons"). The phone carries the same rules in
 * `mobile/lib/shared/payee_look.dart`, and both test the same vectors, so a payee looks the same
 * on both.
 */

/** One of the eight `--mono-N-bg` / `--mono-N-ink` pairs. */
export type MonogramPair = 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8;

export interface CategoryLook {
  readonly icon: IconName;
  readonly pair: MonogramPair;
}

/** `(h mod 8) + 1`, where `h` hashes the trimmed, NFC, lower-cased name by code point. */
export function monogramPair(name: string): MonogramPair {
  let h = 0;
  for (const c of name.trim().normalize('NFC').toLowerCase()) {
    h = (Math.imul(h, 31) + (c.codePointAt(0) ?? 0)) >>> 0;
  }
  return ((h % 8) + 1) as MonogramPair;
}

/** The first code point of the first two words, or the first two of one word; `?` when empty. */
export function initials(name: string): string {
  const words = name
    .normalize('NFC')
    .split(/[^\p{L}\p{N}]+/u)
    .filter(Boolean);
  if (words.length === 0) {
    return '?';
  }
  const picked =
    words.length === 1 ? [...words[0]].slice(0, 2) : words.slice(0, 2).map((w) => [...w][0]);
  return picked.join('').toUpperCase();
}

const TABLE: readonly (readonly [readonly string[], IconName, MonogramPair])[] = [
  [['grocer', 'grocery', 'groceries', 'food shop', 'supermarket'], 'cart', 1],
  [['eating out', 'restaurant', 'takeaway', 'dining', 'coffee', 'cafe'], 'fork', 2],
  [['transport', 'transit', 'bus', 'train', 'parking'], 'bus', 3],
  [['fuel', 'gas', 'petrol', 'charging'], 'fuel', 7],
  [['car', 'vehicle', 'auto'], 'car', 3],
  [['utilities', 'electric', 'power', 'water', 'energy'], 'bolt', 5],
  [['rent', 'mortgage', 'housing', 'home'], 'house', 4],
  [['phone', 'mobile', 'internet', 'broadband'], 'phone', 8],
  [['insurance'], 'shield', 3],
  [['streaming', 'subscriptions', 'entertainment'], 'play', 8],
  [['pets', 'vet'], 'paw', 7],
  [['gifts', 'gift'], 'gift', 7],
  [['travel', 'holiday', 'vacation'], 'globe', 3],
  [['savings', 'saving'], 'piggy', 6],
  [['salary', 'wages', 'pay', 'income'], 'briefcase', 6],
  [['tax', 'taxes', 'bills'], 'receipt', 4],
  [['health', 'medical', 'pharmacy'], 'heart', 7],
  [['cleaning', 'cleaner', 'household'], 'sparkle', 6],
];

const words = (text: string) =>
  ` ${text
    .toLowerCase()
    .split(/[^\p{L}\p{N}]+/u)
    .join(' ')} `;

/** The icon for a category, by keyword on its name and then its parent's; null for none. */
export function categoryLook(
  name: string | null,
  parentName: string | null = null,
): CategoryLook | null {
  for (const candidate of [name, parentName]) {
    if (!candidate) {
      continue;
    }
    const spaced = words(candidate);
    const row = TABLE.find(([keywords]) => keywords.some((k) => spaced.includes(` ${k} `)));
    if (row) {
      return { icon: row[1], pair: row[2] };
    }
  }
  return null;
}
