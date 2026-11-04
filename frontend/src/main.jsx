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
    colorPrimary: '#255041',
    colorInfo: '#255041',
    colorInfoBg: '#e2ece4',
    colorInfoBorder: '#5a7858',
    colorSuccess: '#3f725a',
    colorWarning: '#a8681f',
    colorWarningBg: '#f6e6cf',
    colorWarningBorder: '#b19273',
    colorError: '#a63d22',
    fontFamily: 'Vazirmatn, Tahoma, sans-serif',
    borderRadius: 10,
    controlHeight: 36,
    colorBgLayout: '#e4d5bd',
    colorBgContainer: '#fffdf9',
    colorBgElevated: '#fffdf9',
    colorText: '#21170f',
    colorTextHeading: '#1a120b',
    colorTextSecondary: '#4f3d2e',
    colorTextTertiary: '#5e4a38',
    colorTextQuaternary: '#6d5945',
    colorTextPlaceholder: '#6d5945',
    colorTextDisabled: '#6d5945',
    colorBorder: '#8a7555',
    colorBorderSecondary: '#b59a78',
    colorSplit: '#b59a78',
    colorBgContainerDisabled: '#efe3d0',
  },
  components: {
    Layout: { siderBg: '#fffdf9', lightSiderBg: '#fffdf9', headerBg: 'transparent' },
    Menu: { itemBg: 'transparent', itemColor: '#21170f', itemHoverBg: '#f1e4d0', itemSelectedBg: '#255041', itemSelectedColor: '#fff6e8', itemBorderRadius: 12, itemHeight: 40, itemMarginBlock: 2, groupTitleColor: '#5e4a38', groupTitleFontSize: 12.5, activeBarBorderWidth: 0 },
    Table: { headerBg: '#255041', headerColor: '#f7ecd9', borderColor: '#b59a78', rowHoverBg: '#eaddc3', cellPaddingBlockSM: 6, headerBorderRadius: 10 },
    Card: { borderRadiusLG: 20, headerFontSizeSM: 16 },
    Descriptions: { labelBg: '#f1e4d0' },
  },
}

createRoot(document.getElementById('root')).render(
  <ConfigProvider direction="rtl" locale={faIR} theme={theme}>
    <AntApp>
      <BrowserRouter>
        <App />
      </BrowserRouter>
    </AntApp>
  </ConfigProvider>,
)
