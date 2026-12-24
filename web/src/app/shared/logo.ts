import { Component } from '@angular/core';

/** The full logo, in the colours of tokens.css. Made by scripts/make_logo.mjs: change it there. */
@Component({
  selector: 'app-logo',
  template: `<svg class="logo" viewBox="0 0 200 200" aria-hidden="true">
    <path
      d="M26 132A80 80 0 0 1 62 21M112 10A80 80 0 0 1 174 132"
      fill="none"
      stroke="var(--logo-lead)"
      stroke-width="7"
      stroke-linecap="round"
    />
    <path
      transform="translate(101 80) scale(.365)"
      d="M-107 -127L-91 -121L-87 -117L-93 -119L-87 -114L-90 -113L-89 -111L-75 -119L-68 -138L-68 -146L-75 -150L-75 -156L-62 -165L-75 -176L-74 -178L-57 -170L-50 -164L-41 -165L-46 -173L-63 -182L-59 -175L-79 -183L-81 -176L-88 -180L-93 -177L-94 -173L-101 -175L-99 -180L-97 -178L-94 -181L-94 -178L-91 -179L-96 -185L-94 -193L-77 -199L-55 -200L-44 -184L1 -146L17 -114L42 -82L45 -70L43 -69L43 -73L40 -72L40 -63L48 -62L48 -66L52 -68L56 -65L68 -19L73 -14L75 -14L78 0L90 10L99 25L102 40L101 42L104 44L107 53L108 84L103 110L91 136L53 167L1 183L-8 191L-21 195L-56 186L-68 177L-74 168L-83 140L-82 135L-96 94L-98 93L-98 90L-93 88L-99 65L-96 58L-101 31L-101 12L-111 -36L-107 -39L-103 -53L-101 -54L-104 -44L-101 -43L-102 -39L-106 -35L-102 -34L-107 -28L-104 -22L-105 -15L-99 -13L-97 -17L-101 -24L-97 -29L-101 -39L-97 -45L-93 -69L-88 -71L-84 -88L-89 -98L-88 -106L-98 -119L-112 -124ZM-115 -169L-113 -172L-107 -170L-107 -165L-110 -164ZM-101 -71L-102 -65L-99 -61L-99 -56L-103 -66Z"
      fill="var(--logo-lead)"
    />
    <path
      class="wave w1"
      d="M148.9 68.2A52 52 0 0 1 148.9 103.8M51.1 68.2A52 52 0 0 0 51.1 103.8"
      fill="none"
      stroke="var(--logo-wave)"
      stroke-width="5"
      stroke-linecap="round"
    />
    <path
      class="wave w2"
      d="M158.3 64.8A62 62 0 0 1 158.3 107.2M41.7 64.8A62 62 0 0 0 41.7 107.2"
      fill="none"
      stroke="var(--logo-wave)"
      stroke-width="5"
      stroke-linecap="round"
    />
    <path
      class="wave w3"
      d="M167.7 61.4A72 72 0 0 1 167.7 110.6M32.3 61.4A72 72 0 0 0 32.3 110.6"
      fill="none"
      stroke="var(--logo-wave)"
      stroke-width="5"
      stroke-linecap="round"
    />
    <g transform="translate(100 92) scale(.82)">
      <path
        d="M0-27 29 23H-29Z"
        fill="var(--logo-edge)"
        stroke="var(--logo-edge)"
        stroke-width="13"
        stroke-linejoin="round"
      />
      <path
        d="M0-22 24.500 20.500H-24.500Z"
        fill="var(--logo-sign)"
        stroke="var(--logo-sign)"
        stroke-width="2.500"
        stroke-linejoin="round"
      />
      <path
        d="M-4-9h8l-2 17h-4Z"
        fill="var(--logo-mark)"
        stroke="var(--logo-mark)"
        stroke-width="2"
        stroke-linejoin="round"
      />
      <circle cy="14.500" r="3.800" fill="var(--logo-mark)" />
    </g>
    <path
      d="M10 150C30 124 170 124 190 150 170 182 30 182 10 150Z"
      fill="var(--page)"
      stroke="var(--page)"
      stroke-width="8"
    />
    <path
      d="M50.9 134.1L37.0 136.9L25.2 140.4L16.0 144.8L10.0 150.0L16.0 156.4L25.2 161.8L37.0 166.2L50.9 169.6L53.1 169.9L55.2 133.5Z"
      fill="var(--logo-part1)"
    />
    <path
      d="M82.9 130.9L66.4 132.1L57.2 133.3L55.1 170.3L66.4 172.0L82.9 173.5L99.2 174.0L99.8 130.5Z"
      fill="var(--logo-part2)"
    />
    <path
      d="M133.6 132.1L117.1 130.9L101.8 130.5L101.2 174.0L117.1 173.5L133.6 172.0L146.1 170.1L144.6 133.5Z"
      fill="var(--logo-part3)"
    />
    <path
      d="M149.1 169.6L163.0 166.2L174.8 161.8L184.0 156.4L190.0 150.0L184.0 144.8L174.8 140.4L163.0 136.9L149.1 134.1L146.6 133.8L148.1 169.7Z"
      fill="var(--logo-part4)"
    />
    <g fill="none" stroke="#fff" stroke-linecap="round" transform="translate(36 151) scale(.86)">
      <path
        d="M-12-5c3-3 5-3 8 0s5 3 8 0 5-3 8 0M-12 3c3-3 5-3 8 0s5 3 8 0 5-3 8 0M-9 10.500c2-2 4-2 6 0s4 2 6 0 4-2 6 0"
        stroke-width="3.4"
      />
    </g>
    <g fill="none" stroke="#fff" stroke-linecap="round" transform="translate(79 154) scale(1.050)">
      <circle r="5" stroke-width="4.200" />
      <path
        d="M-6.200-1C-6-8 0-12 9-12M6.200 1C6 8 0 12-9 12M1.500-6.200C6-6 11-3 12 3M-1.500 6.200C-6 6-11 3-12-3"
        stroke-width="2.6"
      />
    </g>
    <g fill="#fff" transform="translate(122 154) scale(1.050)">
      <path d="M-7 1a5 5 0 0 1 .5-10 7 7 0 0 1 13-1A5.500 5.500 0 0 1 7.500 1H4l1-3-7 3Z" />
      <path d="M2-1-5 7h4l-2.500 6L6 4.500H1.500L4-1Z" />
    </g>
    <g fill="#fff" transform="translate(164 150) scale(.82)">
      <path d="M-13 11V-9c0-2 2-3 3.500-1.500L11 11Z" />
      <circle cx="1" cy="-7" r="3.200" />
      <circle cx="8" r="3.700" />
    </g>
    <path d="M9 159C32 190 168 190 191 159 172 206 28 206 9 159Z" fill="var(--logo-lead)" />
  </svg>`,
})
export class Logo {}
