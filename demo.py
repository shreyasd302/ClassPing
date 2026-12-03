"""Try WhatsApp-style onboarding in the terminal with no Meta account."""
from pathlib import Path
from registration import connect, process_message

root=Path(__file__).resolve().parent
phone='919999999999'
with connect(root/'demo.db') as db:
    print('ClassPing demo — type HI, A, START, 30, TODAY, STATUS, ELECTIVES, STOP. Type EXIT to quit.')
    while True:
        command=input('You: ').strip()
        if command.upper()=='EXIT':break
        print('Bot:',process_message(db,phone,command,root/'classes.csv'))
