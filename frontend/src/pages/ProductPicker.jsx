import { Form } from 'antd'
import { SelectBox } from '../components/Fields.jsx'

/** Commodity → type → variety, where varieties depend on the commodity chosen (panel note on نژاد کالا). */
export function NutFields({ name, prefix, lists, stage }) {
  const form = Form.useFormInstance()
  const path = (f) => (name === undefined ? [f] : [name, f])
  const full = (f) => (name === undefined ? [f] : [...(prefix || []), name, f])
  const commodityId = Form.useWatch(full('commodityId'), form)
  const typeOptions = lists.types.filter((t) => !stage || t.row.stage === stage || t.row.stage === 'BOTH')
  return (
    <>
      <Form.Item name={path('commodityId')} label="کالا" rules={[{ required: true, message: 'الزامی' }]}>
        <SelectBox options={lists.commodities} style={{ width: 120 }}
          onChange={() => form.setFieldValue(full('varietyId'), undefined)} />
      </Form.Item>
      <Form.Item name={path('productTypeId')} label="نوع کالا" rules={[{ required: true, message: 'الزامی' }]}>
        <SelectBox options={typeOptions} style={{ width: 150 }} />
      </Form.Item>
      <Form.Item name={path('varietyId')} label="نژاد کالا">
        <SelectBox options={lists.varieties.filter((v) => v.row.commodityId === commodityId)} style={{ width: 130 }} />
      </Form.Item>
    </>
  )
}
