import io
import unittest
from fastapi.testclient import TestClient
from app import app

client = TestClient(app)

class ApiTests(unittest.TestCase):
    def test_health(self):
        res = client.get('/health')
        self.assertEqual(res.status_code, 200)
        self.assertEqual(res.json(), {'ok': True})

    def test_timetable_get(self):
        res = client.get('/api/timetable')
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertIsInstance(data, list)
        self.assertGreater(len(data), 0)

    def test_upload_csv(self):
        csv_content = (
            "date,start,end,course_code,group,room,block,source,review_required\n"
            "2026-11-25,09:00,12:00,TESTCOURSE,A,Room 101,Block 1,test.csv,NO\n"
        ).encode('utf-8')
        res = client.post('/api/upload-timetable', files={'file': ('custom.csv', io.BytesIO(csv_content), 'text/csv')})
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertEqual(data['count'], 1)
        self.assertEqual(data['classes'][0]['course_code'], 'TESTCOURSE')
        self.assertEqual(data['classes'][0]['room'], 'Room 101')

    def test_upload_json(self):
        json_content = b'[{"date":"2026-11-26","start":"10:00","end":"12:00","course_code":"JSON101","group":"B","room":"F02","block":"B1","review_required":"NO"}]'
        res = client.post('/api/upload-timetable', files={'file': ('schedule.json', io.BytesIO(json_content), 'application/json')})
        self.assertEqual(res.status_code, 200)
        data = res.json()
        self.assertEqual(data['count'], 1)
        self.assertEqual(data['classes'][0]['course_code'], 'JSON101')

if __name__ == '__main__':
    unittest.main()
