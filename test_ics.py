def make_ics(events, lead_minutes=30):
    lines = [
        'BEGIN:VCALENDAR',
        'VERSION:2.0',
        'PRODID:-//ClassPing//NONSGML Timetable//EN',
        'CALSCALE:GREGORIAN',
        'METHOD:PUBLISH'
    ]
    for e in events:
        start_str = e['date'].replace('-', '') + 'T' + e['start'].replace(':', '') + '00'
        end_str = e['date'].replace('-', '') + 'T' + e['end'].replace(':', '') + '00'
        uid = f"{e['date']}_{e['start']}_{e['course_code']}_{e.get('group', '')}@classping"
        summary = e['course_code'] + (f" ({e['group']})" if e.get('group') else '')
        room = e.get('room', 'TBA')
        lines += [
            'BEGIN:VEVENT',
            f'UID:{uid}',
            f'DTSTART:{start_str}',
            f'DTEND:{end_str}',
            f'SUMMARY:{summary}',
            f'LOCATION:Room {room}',
            f'DESCRIPTION:Course: {summary}\\nClassroom: Room {room}',
            'BEGIN:VALARM',
            f'TRIGGER:-PT{lead_minutes}M',
            'ACTION:DISPLAY',
            f'DESCRIPTION:Class in Room {room} starts in {lead_minutes} mins!',
            'END:VALARM',
            'END:VEVENT'
        ]
    lines.append('END:VCALENDAR')
    return '\r\n'.join(lines)

if __name__ == '__main__':
    sample = [{'date':'2026-11-23', 'start':'08:00', 'end':'11:00', 'course_code':'NEGA', 'group':'A', 'room':'F01'}]
    print(make_ics(sample, 30))
