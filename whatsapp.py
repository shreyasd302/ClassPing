"""Meta WhatsApp Cloud API transport. Dry-run unless explicitly enabled."""
import json
import os
import urllib.error
import urllib.request

class WhatsAppClient:
    def __init__(self):
        self.enabled = os.getenv('WHATSAPP_SEND_ENABLED', 'false').lower() == 'true'
        self.token = os.getenv('WHATSAPP_ACCESS_TOKEN', '')
        self.number_id = os.getenv('WHATSAPP_PHONE_NUMBER_ID', '')
        self.graph_version = os.getenv('WHATSAPP_GRAPH_VERSION', 'v23.0')

    def _send(self, payload):
        if not self.enabled:
            print('[DRY RUN] WhatsApp:', json.dumps(payload, ensure_ascii=False))
            return {'dry_run': True}
        if not self.token or not self.number_id:
            raise RuntimeError('Set WHATSAPP_ACCESS_TOKEN and WHATSAPP_PHONE_NUMBER_ID')
        url = f'https://graph.facebook.com/{self.graph_version}/{self.number_id}/messages'
        req = urllib.request.Request(url, data=json.dumps(payload).encode(), method='POST', headers={
            'Authorization': 'Bearer ' + self.token,
            'Content-Type': 'application/json',
        })
        with urllib.request.urlopen(req, timeout=15) as res:
            return json.loads(res.read())

    def send_text(self, phone, text):
        """Only allowed during an open 24h WhatsApp customer-service window."""
        return self._send({'messaging_product':'whatsapp','to':phone,'type':'text','text':{'body':text[:4096]}})

    def send_reminder_template(self, phone, course, starts, room, lead):
        """Requires approved template class_reminder_v1, language en_US, 4 body variables."""
        return self._send({'messaging_product':'whatsapp','to':phone,'type':'template','template':{
            'name':os.getenv('WHATSAPP_REMINDER_TEMPLATE', 'class_reminder_v1'),
            'language':{'code':os.getenv('WHATSAPP_TEMPLATE_LANGUAGE','en_US')},
            'components':[{'type':'body','parameters':[
                {'type':'text','text':str(course)}, {'type':'text','text':str(starts)},
                {'type':'text','text':str(room)}, {'type':'text','text':str(lead)},
            ]}]
        }})
