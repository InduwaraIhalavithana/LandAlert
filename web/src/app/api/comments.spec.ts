import { type Comment, type CommentPage, lengthOf, merged } from './comments';

const page = (more: boolean, ...ids: number[]): CommentPage => ({
  comments: ids.map((id): Comment => ({ id, text: `Number ${id}`, postedAt: '', member: 1 })),
  more,
});
const ids = (p: CommentPage) => p.comments.map((c) => c.id);

describe('merged', () => {
  it('puts new ones on top and keeps the older ones that were opened', () => {
    const all = merged(page(false, 9, 8, 7, 6, 5, 4), page(true, 10, 9, 8));
    expect(ids(all)).toEqual([10, 9, 8, 7, 6, 5, 4]);
    expect(all.more).toBe(false);
  });
  it('drops one that was deleted', () => {
    expect(ids(merged(page(false, 9, 8, 7, 6), page(true, 9, 7)))).toEqual([9, 7, 6]);
  });
  it('is the new page when that is all there is', () => {
    expect(ids(merged(page(false, 9, 8), page(false)))).toEqual([]);
    expect(ids(merged(page(true, 9, 8, 7), page(false, 9, 7)))).toEqual([9, 7]);
  });
  it('never leaves a hole between the new and the old ones', () => {
    const all = merged(page(false, 5, 4, 3), page(true, 30, 29, 28));
    expect(ids(all)).toEqual([30, 29, 28]);
    expect(all.more).toBe(true);
  });
  it('still knows that there are more when nothing older was opened', () => {
    expect(merged(page(true, 9, 8), page(true, 10, 9)).more).toBe(true);
  });
});

it('counts an emoji as one character and no spaces around the text', () => {
  expect(lengthOf('  🌊🌊 a \n')).toBe(4);
});
