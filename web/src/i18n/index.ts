import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';
import dayjs from 'dayjs';
import 'dayjs/locale/de';
import 'dayjs/locale/en';
import { de } from './de';
import { en } from './en';

export type Language = 'de' | 'en';

const STORAGE_KEY = 'mcas.language';

function initialLanguage(): Language {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    if (stored === 'de' || stored === 'en') return stored;
  } catch {
    // storage unavailable (private mode): fall back to the browser language
  }
  return navigator.language.toLowerCase().startsWith('de') ? 'de' : 'en';
}

const language = initialLanguage();
dayjs.locale(language);

void i18n.use(initReactI18next).init({
  resources: { de: { translation: de }, en: { translation: en } },
  lng: language,
  fallbackLng: 'de',
  interpolation: { escapeValue: false },
  returnNull: false,
});

export function setLanguage(next: Language) {
  try {
    localStorage.setItem(STORAGE_KEY, next);
  } catch {
    // ignore: the choice just won't survive a reload
  }
  dayjs.locale(next);
  document.documentElement.lang = next;
  void i18n.changeLanguage(next);
}

/** BCP 47 locale for Intl formatting. */
export function currentLocale(): string {
  return i18n.language === 'de' ? 'de-DE' : 'en-GB';
}

export default i18n;
