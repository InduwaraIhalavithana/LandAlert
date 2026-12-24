import { type Division, nameOf, search } from './divisions';

const colombo: Division = {
  code: 'LK-1103',
  districtCode: 'LK-11',
  nameEn: 'Colombo',
  nameSi: 'කොළඹ',
  nameTa: 'கொழும்பு',
};
const jaEla: Division = {
  code: 'LK-1221',
  districtCode: 'LK-12',
  nameEn: 'Ja Ela',
  nameSi: 'ජා-ඇල',
  nameTa: 'யா-எலை',
};

describe('divisions', () => {
  it.each([
    ['colom', colombo],
    ['කොළ', colombo],
    ['கொழு', colombo],
    ['JA-ELA', jaEla],
    ['ජා ඇල', jaEla],
  ])('finds %s in any language', (text, expected) => {
    expect(search([colombo, jaEla], text)).toEqual([expected]);
  });

  it('shows everything for an empty search and nothing for an unknown name', () => {
    expect(search([colombo, jaEla], '  ')).toHaveLength(2);
    expect(search([colombo, jaEla], 'Atlantis')).toEqual([]);
  });

  it('puts names that start with the text first', () => {
    const kaduwela = { ...colombo, nameEn: 'Kaduwela' };
    const weligama = { ...jaEla, nameEn: 'Weligama' };
    expect(search([kaduwela, weligama], 'wel')).toEqual([weligama, kaduwela]);
  });

  it('gives the name in the chosen language', () => {
    expect([nameOf(colombo, 'en'), nameOf(colombo, 'si'), nameOf(colombo, 'ta')]).toEqual([
      'Colombo',
      'කොළඹ',
      'கொழும்பு',
    ]);
  });
});
