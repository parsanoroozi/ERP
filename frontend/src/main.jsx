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
    colorPrimary: '#3d6a2b',
    fontFamily: 'Vazirmatn, Tahoma, sans-serif',
    borderRadius: 6,
    colorBgLayout: '#f4f6f3',
  },
  components: {
    Layout: { siderBg: '#1f2a22', headerBg: '#ffffff' },
    Menu: { darkItemBg: '#1f2a22', darkSubMenuItemBg: '#18211a', darkItemSelectedBg: '#3d6a2b' },
    Table: { headerBg: '#eef2eb', cellPaddingBlockSM: 6 },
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
