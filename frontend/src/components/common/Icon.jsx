import styles from './Icon.module.css'

export default function Icon({ name }) {
  switch (name) {
    case 'home': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M560 2170L560 3430L910 3780L1820 3780L1820 2870L2030 2660L2450 2660L2660 2870L2660 3780L3570 3780L3920 3430L3920 2170L2590 840L1890 840ZM840 2310L2030 1120L2450 1120L3640 2310L3640 3290L3430 3500L2940 3500L2940 2730L2590 2380L1890 2380L1540 2730L1540 3500L1050 3500L840 3290Z"/></svg>
)
    case 'collection': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M3780 1750L3780 3080L4060 3080L4060 1610L3290 840L1680 840L1680 1120L3150 1120ZM560 2310L560 3290L1190 3920L2730 3920L3360 3290L3360 2310L2730 1680L1190 1680ZM2590 1960L3080 2450L3080 3150L2590 3640L1330 3640L840 3150L840 2450L1330 1960Z"/></svg>
)
    case 'file': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M2800 1820L1680 1820L1680 2100L2800 2100ZM3500 1610L2590 700L980 700L980 3780L3500 3780ZM2450 980L3220 1750L3220 3500L1260 3500L1260 980ZM1680 2660L1680 2940L2800 2940L2800 2660Z"/></svg>
)
    case 'profile': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M1400 1050L1400 1750L1890 2240L2590 2240L3080 1750L3080 1050L2590 560L1890 560ZM2450 840L2800 1190L2800 1610L2450 1960L2030 1960L1680 1610L1680 1190L2030 840ZM1610 2800L2870 2800L3500 3430L3500 3640L3780 3640L3780 3290L3010 2520L1470 2520L700 3290L700 3640L980 3640L980 3430Z"/></svg>
)
    case 'add': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M1610 2100L700 2100L700 2380L1750 2380L2380 1750L2380 700L2100 700L2100 1610ZM2100 2730L2100 3780L2380 3780L2380 2870L2870 2380L3780 2380L3780 2100L2730 2100Z"/></svg>
)
    case 'menu': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M3780 1120L700 1120L700 1400L3780 1400ZM700 2100L700 2380L3780 2380L3780 2100ZM700 3080L700 3360L3780 3360L3780 3080Z"/></svg>
)
    case 'close': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M2765 1925L3465 1225L3255 1015L2555 1715ZM1225 1015L1015 1225L3255 3465L3465 3255ZM1925 2765L1715 2555L1015 3255L1225 3465Z"/></svg>
)
    case 'next': return (<svg xmlns="http://www.w3.org/2000/svg" className={styles.icon} viewBox="0 0 4480 4480" aria-hidden="true"><path fill="currentColor" fillRule="evenodd" d="M700 2100L700 2380L3290 2380L2415 3255L2625 3465L3850 2240L2625 1015L2415 1225L3290 2100Z"/></svg>
)
    default: return null
  }
}
