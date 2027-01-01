export const SITE = import.meta.env.MODE === 'site'
export const HR_ONLY = import.meta.env.VITE_HR_ONLY === 'true'

export const LIMITED = HR_ONLY || SITE
export const HR_SETTINGS_TABS = ['shifts', 'holidays', 'branches', 'company', 'import']
export const SITE_SETTINGS_TABS = [...HR_SETTINGS_TABS, 'commodities', 'types', 'varieties']
