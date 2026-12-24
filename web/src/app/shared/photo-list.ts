import ella from '../../styles/photos/ella.webp';
import galle from '../../styles/photos/galle.webp';
import gallePhone from '../../styles/photos/galle-phone.webp';
import storm from '../../styles/photos/storm.webp';
import stormPhone from '../../styles/photos/storm-phone.webp';
import dawn from '../../styles/photos/dawn.webp';
import dawnPhone from '../../styles/photos/dawn-phone.webp';
import clouds from '../../styles/photos/clouds.webp';
import cloudsPhone from '../../styles/photos/clouds-phone.webp';
import mirissa from '../../styles/photos/mirissa.webp';
import mirissaPhone from '../../styles/photos/mirissa-phone.webp';
import ellaRock from '../../styles/photos/ella-rock.webp';
import ellaRockPhone from '../../styles/photos/ella-rock-phone.webp';
import knuckles from '../../styles/photos/knuckles.webp';
import knucklesPhone from '../../styles/photos/knuckles-phone.webp';
import ellaPhone from '../../styles/photos/ella-phone.webp';
import type { Messages } from '../i18n/en';

const BY_4 = { name: 'CC BY 4.0', url: 'https://creativecommons.org/licenses/by/4.0/' };
const BY_2 = { name: 'CC BY 2.0', url: 'https://creativecommons.org/licenses/by/2.0/' };
/** Our cropped copies must keep this same licence. */
const BY_SA_4 = { name: 'CC BY-SA 4.0', url: 'https://creativecommons.org/licenses/by-sa/4.0/' };
const CC0 = { name: 'CC0', url: 'https://creativecommons.org/publicdomain/zero/1.0/' };

/** Every photo needs its licence, its maker and a link: the home page prints them at the bottom, from this list. */
export interface Photo {
  readonly theme: 'light' | 'dark';
  readonly wide: string;
  readonly phone: string;
  readonly name: keyof Messages;
  readonly by: string;
  readonly page: string;
  readonly licence: { readonly name: string; readonly url: string };
}

export const PHOTOS: readonly Photo[] = [
  {
    theme: 'dark',
    wide: galle,
    phone: gallePhone,
    name: 'photoGalle',
    by: 'Philip Nalangan',
    page: 'https://commons.wikimedia.org/wiki/File:Galle_Lighthouse_1.jpg',
    licence: BY_4,
  },
  {
    theme: 'light',
    wide: ella,
    phone: ellaPhone,
    name: 'photoElla',
    by: 'Vyacheslav Argenberg',
    page: 'https://commons.wikimedia.org/wiki/File:Ella_Valley,_Sri_Lanka,_Slopes.jpg',
    licence: BY_4,
  },
  {
    theme: 'dark',
    wide: storm,
    phone: stormPhone,
    name: 'photoStorm',
    by: 'Nethmi Gunasekera',
    page: 'https://commons.wikimedia.org/wiki/File:Dark_clouds_gathering_before_a_storm.jpg',
    licence: BY_SA_4,
  },
  {
    theme: 'dark',
    wide: dawn,
    phone: dawnPhone,
    name: 'photoDawn',
    by: 'MalinduEhala',
    page: 'https://commons.wikimedia.org/wiki/File:Just_before_morning.jpg',
    licence: BY_SA_4,
  },
  {
    theme: 'dark',
    wide: clouds,
    phone: cloudsPhone,
    name: 'photoClouds',
    by: 'Peyman Zehtab Fard',
    page: 'https://commons.wikimedia.org/wiki/File:Sri_Lanka_Ella_(16520384968).jpg',
    licence: BY_2,
  },
  {
    theme: 'light',
    wide: mirissa,
    phone: mirissaPhone,
    name: 'photoMirissa',
    by: 'dronepicr',
    page: 'https://commons.wikimedia.org/wiki/File:Mirissa_beach_aerial_(29448581263).jpg',
    licence: BY_2,
  },
  {
    theme: 'light',
    wide: ellaRock,
    phone: ellaRockPhone,
    name: 'photoEllaRock',
    by: 'Vyacheslav Argenberg',
    page: 'https://commons.wikimedia.org/wiki/File:Ella,_Sri_Lanka,_Ella_rock.jpg',
    licence: BY_4,
  },
  {
    theme: 'light',
    wide: knuckles,
    phone: knucklesPhone,
    name: 'photoKnuckles',
    by: 'Javith Dulnita',
    page: 'https://commons.wikimedia.org/wiki/File:Knuckles_5.jpg',
    licence: CC0,
  },
];
