import color from '../assets/logo-mark.png'
import white from '../assets/logo-mark-white.png'

/** The brand mark: colour on light, all white on dark. CSS picks one by <html data-theme>. */
export function BumiLogo() {
  return (
    <span className="bumi-logo">
      <img className="bumi-logo-light" src={color} alt="" />
      <img className="bumi-logo-dark" src={white} alt="" />
    </span>
  )
}
