import React from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { ConfigProvider, App as AntApp } from 'antd'
import faIR from 'antd/locale/fa_IR'
import 'vazirmatn/Vazirmatn-font-face.css'
import './styles.css'
import App from './App.jsx'

const theme = {
  token: {
    colorPrimary: '#014023',
    colorInfo: '#014023',
    colorInfoBg: '#e3f3ea',
    colorInfoBorder: 'transparent',
    colorSuccess: '#03944f',
    colorWarning: '#b77900',
    colorWarningBg: '#fff4d6',
    colorWarningBorder: 'transparent',
    colorError: '#d4050d',
    fontFamily: 'Vazirmatn, Tahoma, sans-serif',
    borderRadius: 10,
    controlHeight: 36,
    colorBgLayout: '#e0dcdd',
    colorBgContainer: '#ffffff',
    colorBgElevated: '#ffffff',
    colorText: '#111111',
    colorTextHeading: '#0a0a0a',
    colorTextSecondary: '#4a4a4a',
    colorTextTertiary: '#5c5c5c',
    colorTextQuaternary: '#6b6b6b',
    colorTextPlaceholder: '#6b6b6b',
    colorTextDisabled: '#6b6b6b',
    colorBorder: 'transparent',
    colorBorderSecondary: '#e4e2e2',
    colorSplit: '#e4e2e2',
    colorFillTertiary: '#ebe9e9',
    colorFillSecondary: '#e0dcdd',
    colorBgContainerDisabled: '#ececec',
  },
  components: {
    Layout: { siderBg: '#ffffff', lightSiderBg: '#ffffff', headerBg: 'transparent' },
    Menu: { itemBg: 'transparent', itemColor: '#111111', itemHoverBg: '#eeeded', itemSelectedBg: '#014023', itemSelectedColor: '#ffffff', itemBorderRadius: 12, itemHeight: 40, itemMarginBlock: 2, groupTitleColor: '#5c5c5c', groupTitleFontSize: 12.5, activeBarBorderWidth: 0 },
    Table: { headerBg: '#014023', headerColor: '#ffffff', borderColor: '#e4e2e2', rowHoverBg: '#e7f3ec', cellPaddingBlockSM: 6, headerBorderRadius: 10 },
    Card: { borderRadiusLG: 20, headerFontSizeSM: 16 },
    Descriptions: { labelBg: '#eeeded' },
    Button: { defaultBg: '#ebe9e9', defaultBorderColor: 'transparent', defaultHoverBg: '#dfdcdc', defaultHoverBorderColor: 'transparent', defaultHoverColor: '#014023', defaultActiveBg: '#d5d2d2', defaultActiveBorderColor: 'transparent', defaultActiveColor: '#014023', defaultShadow: 'none', primaryShadow: 'none', dangerShadow: 'none' },
    Checkbox: { colorBorder: '#7a7a7a' },
    Radio: { colorBorder: '#7a7a7a' },
  },
}

const filled = { variant: 'filled' }

createRoot(document.getElementById('root')).render(
  <ConfigProvider direction="rtl" locale={faIR} theme={theme} input={filled} textArea={filled} inputNumber={filled} select={filled} datePicker={filled} form={filled}>
    <AntApp>
      <BrowserRouter>
        <App />
      </BrowserRouter>
    </AntApp>
  </ConfigProvider>,
)
