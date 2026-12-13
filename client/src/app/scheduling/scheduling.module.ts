import { NgModule } from '@angular/core';
import { CommonModule } from '@angular/common';

import { SchedulingRoutingModule } from './scheduling-routing.module';
import { ScheduleManageComponent } from './manage/schedule-manage.component';
import { ScheduleManageContainerComponent } from './manage/schedule-manage-container.component';
import {MatToolbarModule} from '@angular/material/toolbar';
import {MatButtonModule} from '@angular/material/button';
import {MatOptionModule} from '@angular/material/core';
import {MatSelectModule} from '@angular/material/select';
import {DragDropModule} from '@angular/cdk/drag-drop';
import {GridsterModule} from 'angular-gridster2';
import {MatIconModule} from '@angular/material/icon';
import {MatButtonToggle, MatButtonToggleGroup} from '@angular/material/button-toggle';
import {MatDialogModule} from '@angular/material/dialog';
import {MatFormFieldModule} from '@angular/material/form-field';
import {MatInputModule} from '@angular/material/input';
import {FormsModule} from '@angular/forms';
import {ManualAssignmentsDialogComponent} from './manage/manual-assignments-dialog.component';


@NgModule({
  declarations: [
    ScheduleManageComponent,
    ScheduleManageContainerComponent,
    ManualAssignmentsDialogComponent
  ],
  imports: [
    CommonModule,
    SchedulingRoutingModule,
    MatToolbarModule,
    MatButtonModule,
    MatOptionModule,
    MatSelectModule,
    DragDropModule,
    GridsterModule,
    MatIconModule,
    MatButtonToggleGroup,
    MatButtonToggle,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    FormsModule
  ]
})
export class SchedulingModule { }
